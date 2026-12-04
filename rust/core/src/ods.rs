//! ODS (OpenDocument spreadsheet) reading and writing, ported from the Kotlin `Odf.readOds` / `Odf.writeOds`.
//!
//! Compared with the Kotlin codec this one also keeps cell formats (bold, italic, alignment, fill and the five number
//! formats the engine knows), writes runs of empty cells and rows as `number-*-repeated`, and leaves `;` and `[...]`
//! inside quoted strings of a formula alone. Charts are read and written as chart sub-documents ("Object N/content.xml") that
//! refer to the sheet's cells, as LibreOffice does.

use crate::refs::{parse_ref, ref_name};
use crate::sheet::{CellFmt, ChartSpec, Sheet};
use crate::value::Value;
use crate::xlsx::Workbook;
use crate::xml::{self, esc, Item, Node};
use std::collections::{HashMap, HashSet};
use std::io::{Cursor, Read, Write};

const MAX_PART: u64 = 512 * 1024 * 1024; // guards against zip bombs
const MAX_COL_REPEAT: usize = 64;
const MAX_ROW_REPEAT: usize = 500;
const MIME: &str = "application/vnd.oasis.opendocument.spreadsheet";

// ------------------------------------------------------------------ formulas

/// A sheet name as written before "!" in a formula: quoted when it is not a plain word ('My data'!A1).
fn sheet_prefix(name: &str) -> String {
    if !name.is_empty() && name.chars().all(|c| c.is_alphanumeric() || c == '_') && !name.starts_with(|c: char| c.is_ascii_digit()) {
        format!("{name}!")
    } else {
        format!("'{}'!", name.replace('\'', "''"))
    }
}

/// "of:=SUM([.A1:.B2];[$Sales.B2])" -> "=SUM(A1:B2,Sales!B2)".
pub fn from_odf_formula(f: &str) -> String {
    let f = f.strip_prefix("of:").unwrap_or(f);
    let f = f.strip_prefix("oooc:").unwrap_or(f);
    let chars: Vec<char> = f.chars().collect();
    let mut out = String::with_capacity(f.len());
    let mut i = 0;
    let mut in_str = false;
    while i < chars.len() {
        let c = chars[i];
        if c == '"' {
            in_str = !in_str;
        } else if !in_str && c == '[' {
            if let Some(end) = chars[i..].iter().position(|&x| x == ']') {
                // "[" "$"? sheet? "." ref (":" "$"? sheet? "." ref)? "]"; a quoted sheet name may contain dots.
                let inner: String = chars[i + 1..i + end].iter().collect();
                let body = inner.strip_prefix('$').unwrap_or(&inner);
                let (sheet, rest) = if let Some(q) = body.strip_prefix('\'') {
                    match q.find("'.") {
                        Some(k) => (q[..k].replace("''", "'"), &q[k + 2..]),
                        None => (String::new(), body),
                    }
                } else {
                    match body.find('.') {
                        Some(dot) => (body[..dot].to_string(), &body[dot + 1..]),
                        None => (String::new(), body),
                    }
                };
                if !rest.is_empty() && rest != body {
                    if !sheet.is_empty() {
                        out.push_str(&sheet_prefix(&sheet));
                    }
                    // the second end of a range: ":.B2" or ":$Sheet.B2" (same sheet assumed)
                    let r = match rest.split_once(':') {
                        Some((a, b)) => format!("{}:{}", a, b.rsplit('.').next().unwrap_or(b)),
                        None => rest.to_string(),
                    };
                    out.push_str(&r);
                    i += end + 1;
                    continue;
                }
            }
        } else if !in_str && c == ';' {
            out.push(',');
            i += 1;
            continue;
        }
        out.push(c);
        i += 1;
    }
    out
}

/// Length of a cell reference like `$A$1` at the start of `s`, or None. The character after it must not continue an identifier.
fn cell_ref_len(s: &[char]) -> Option<usize> {
    let mut i = 0;
    if s.get(i) == Some(&'$') {
        i += 1;
    }
    let letters = s[i..].iter().take_while(|c| c.is_ascii_uppercase()).count();
    if !(1..=3).contains(&letters) {
        return None;
    }
    i += letters;
    if s.get(i) == Some(&'$') {
        i += 1;
    }
    let digits = s[i..].iter().take_while(|c| c.is_ascii_digit()).count();
    if !(1..=7).contains(&digits) {
        return None;
    }
    i += digits;
    match s.get(i) {
        Some(c) if c.is_ascii_alphanumeric() || *c == '_' || *c == '(' => None,
        _ => Some(i),
    }
}

/// A sheet name and "!" at the start of `s` ("Sales!" or "'My data'!"): (name, length), or None.
fn sheet_name_at(s: &[char]) -> Option<(String, usize)> {
    if s.first() == Some(&'\'') {
        let mut name = String::new();
        let mut i = 1;
        loop {
            match s.get(i) {
                None => return None,
                Some('\'') if s.get(i + 1) == Some(&'\'') => {
                    name.push('\'');
                    i += 2;
                }
                Some('\'') => {
                    i += 1;
                    break;
                }
                Some(&c) => {
                    name.push(c);
                    i += 1;
                }
            }
        }
        return (s.get(i) == Some(&'!')).then_some((name, i + 1));
    }
    let n = s.iter().take_while(|c| c.is_alphanumeric() || **c == '_' || **c == '.').count();
    (n > 0 && s.get(n) == Some(&'!')).then(|| (s[..n].iter().collect(), n + 1))
}

/// A sheet name as ODF writes it in a reference: $Name, or $'My data' when it is not a plain word.
fn odf_sheet(name: &str) -> String {
    if name.chars().all(|c| c.is_alphanumeric() || c == '_') {
        format!("${name}")
    } else {
        format!("$'{}'", name.replace('\'', "''"))
    }
}

/// "=SUM(A1:B2,1)+Sales!B2" -> "of:=SUM([.A1:.B2];1)+[$Sales.B2]".
pub fn to_odf_formula(f: &str) -> String {
    let chars: Vec<char> = f.strip_prefix('=').unwrap_or(f).chars().collect();
    let mut out = String::from("of:=");
    let mut i = 0;
    let mut in_str = false;
    while i < chars.len() {
        let c = chars[i];
        if c == '"' {
            in_str = !in_str;
        } else if !in_str {
            let prev_ok = i == 0 || !(chars[i - 1].is_ascii_alphanumeric() || matches!(chars[i - 1], '_' | '.' | '['));
            if prev_ok {
                if let Some((name, n0)) = sheet_name_at(&chars[i..]) {
                    if let Some(n1) = cell_ref_len(&chars[i + n0..]) {
                        let sh = odf_sheet(&name);
                        let a: String = chars[i + n0..i + n0 + n1].iter().collect();
                        let j = i + n0 + n1;
                        if chars.get(j) == Some(&':') {
                            if let Some(n2) = cell_ref_len(&chars[j + 1..]) {
                                let b: String = chars[j + 1..j + 1 + n2].iter().collect();
                                out += &format!("[{sh}.{a}:.{b}]");
                                i = j + 1 + n2;
                                continue;
                            }
                        }
                        out += &format!("[{sh}.{a}]");
                        i = j;
                        continue;
                    }
                }
                if let Some(n1) = cell_ref_len(&chars[i..]) {
                    let a: String = chars[i..i + n1].iter().collect();
                    if chars.get(i + n1) == Some(&':') {
                        if let Some(n2) = cell_ref_len(&chars[i + n1 + 1..]) {
                            let b: String = chars[i + n1 + 1..i + n1 + 1 + n2].iter().collect();
                            out += &format!("[.{a}:.{b}]");
                            i += n1 + 1 + n2;
                            continue;
                        }
                    }
                    out += &format!("[.{a}]");
                    i += n1;
                    continue;
                }
            }
            if c == ',' {
                out.push(';');
                i += 1;
                continue;
            }
        }
        out.push(c);
        i += 1;
    }
    out
}

// ------------------------------------------------------------------ reading

/// Plain text of a paragraph-like node: keeps spaces and tabs, drops notes.
fn ptext(n: &Node) -> String {
    let mut s = String::new();
    for item in &n.order {
        match item {
            Item::Text(t) => s.push_str(t),
            Item::Child(i) => {
                let c = &n.children[*i];
                match c.name.as_str() {
                    "text:s" => s.push_str(&" ".repeat(c.attr("text:c").and_then(|v| v.parse().ok()).unwrap_or(1usize).min(10_000))),
                    "text:tab" => s.push('\t'),
                    "text:line-break" => s.push(' '),
                    "text:note" | "office:annotation" => {}
                    _ => s.push_str(&ptext(c)),
                }
            }
        }
    }
    s
}

#[derive(Default, Clone)]
struct StyleDef {
    parent: Option<String>,
    data: Option<String>,
    bold: Option<bool>,
    italic: Option<bool>,
    align: Option<u8>,
    fill: Option<u32>,
    underline: Option<bool>,
    color: Option<u32>,
}

fn number_code(def: &Node) -> u8 {
    match def.name.as_str() {
        "number:percentage-style" => 2,
        "number:date-style" => 5,
        "number:number-style" => {
            let Some(n) = def.child("number:number") else { return 0 };
            let places: Option<u32> = n.attr("number:decimal-places").and_then(|v| v.parse().ok());
            let group = n.attr("number:grouping") == Some("true");
            match (group, places) {
                (true, Some(0)) => 3,
                (true, Some(2)) => 4,
                (false, Some(2)) => 1,
                _ => 0,
            }
        }
        _ => 0,
    }
}

fn collect_styles(root: &Node, styles: &mut HashMap<String, StyleDef>, numbers: &mut HashMap<String, u8>) {
    for tag in ["number:number-style", "number:percentage-style", "number:currency-style", "number:date-style"] {
        for d in root.all(tag) {
            if let Some(name) = d.attr("style:name") {
                numbers.insert(name.to_string(), number_code(d));
            }
        }
    }
    for st in root.all("style:style") {
        if st.attr("style:family") != Some("table-cell") {
            continue;
        }
        let Some(name) = st.attr("style:name") else { continue };
        let mut d = StyleDef { parent: st.attr("style:parent-style-name").map(str::to_string), data: st.attr("style:data-style-name").map(str::to_string), ..Default::default() };
        if let Some(t) = st.child("style:text-properties") {
            d.bold = t.attr("fo:font-weight").map(|w| w == "bold" || w.parse::<u32>().is_ok_and(|n| n >= 600));
            d.italic = t.attr("fo:font-style").map(|s| s == "italic" || s == "oblique");
            d.underline = t.attr("style:text-underline-style").map(|u| u != "none");
            d.color = t.attr("fo:color").and_then(|c| c.strip_prefix('#')).filter(|h| h.len() == 6).and_then(|h| u32::from_str_radix(h, 16).ok()).map(|rgb| 0xFF00_0000 | rgb);
        }
        if let Some(p) = st.child("style:paragraph-properties") {
            d.align = p.attr("fo:text-align").map(|a| match a {
                "start" | "left" => 1,
                "center" => 2,
                "end" | "right" => 3,
                _ => 0,
            });
        }
        if let Some(p) = st.child("style:table-cell-properties") {
            d.fill = p.attr("fo:background-color").map(|c| match c.strip_prefix('#').filter(|h| h.len() == 6).and_then(|h| u32::from_str_radix(h, 16).ok()) {
                Some(rgb) => 0xFF00_0000 | rgb,
                None => 0,
            });
        }
        // Conditional formats name their style by its display name ("ConditionalStyle_1" for "ConditionalStyle_5f_1").
        if let Some(dn) = st.attr("style:display-name").filter(|dn| *dn != name) {
            styles.insert(dn.to_string(), d.clone());
        }
        styles.insert(name.to_string(), d);
    }
}

fn resolve_fmt(name: &str, styles: &HashMap<String, StyleDef>, numbers: &HashMap<String, u8>) -> CellFmt {
    let mut chain: Vec<&StyleDef> = Vec::new();
    let mut cur = Some(name);
    while let Some(n) = cur {
        let Some(d) = styles.get(n) else { break };
        chain.push(d);
        if chain.len() > 8 {
            break;
        }
        cur = d.parent.as_deref();
    }
    let mut f = CellFmt::default();
    // The most distant ancestor first, so nearer styles override it.
    for d in chain.iter().rev() {
        if let Some(b) = d.bold {
            f.bold = b;
        }
        if let Some(i) = d.italic {
            f.italic = i;
        }
        if let Some(a) = d.align {
            f.align = a;
        }
        if let Some(c) = d.fill {
            f.fill = c;
        }
        if let Some(u) = d.underline {
            f.underline = u;
        }
        if let Some(c) = d.color {
            f.color = c;
        }
        if let Some(n) = d.data.as_deref().and_then(|n| numbers.get(n)) {
            f.num = *n;
        }
    }
    f
}

fn attr_count(n: &Node, key: &str) -> usize {
    n.attr(key).and_then(|v| v.parse().ok()).unwrap_or(1usize).max(1)
}

fn cell_text(cell: &Node) -> String {
    if let Some(f) = cell.attr("table:formula") {
        return from_odf_formula(f);
    }
    let paragraphs = || cell.kids("text:p").map(ptext).collect::<Vec<_>>().join("\n");
    match cell.attr("office:value-type") {
        Some("float" | "percentage" | "currency") => cell.attr("office:value").unwrap_or("").to_string(),
        Some("boolean") => (if cell.attr("office:boolean-value") == Some("true") { "TRUE" } else { "FALSE" }).to_string(),
        // Dates become day numbers (shown with the Date format), so formulas can calculate with them.
        Some("date") => {
            let d = cell.attr("office:date-value").unwrap_or("");
            crate::numfmt::date_serial(d).map(crate::numfmt::fmt).unwrap_or_else(|| d.to_string())
        }
        Some("string") => cell.attr("office:string-value").map(str::to_string).unwrap_or_else(paragraphs),
        _ => paragraphs(),
    }
}

/// Reads an .ods file.
pub fn read(bytes: &[u8]) -> Result<Workbook, String> {
    let mut zip = zip::ZipArchive::new(Cursor::new(bytes)).map_err(|e| format!("Not an OpenDocument file: {e}"))?;
    let mut part = |name: &str| -> Option<Node> {
        let f = zip.by_name(name).ok()?;
        let mut v = Vec::new();
        f.take(MAX_PART).read_to_end(&mut v).ok()?;
        xml::parse(&v).ok()
    };
    let content = part("content.xml").ok_or("Not an OpenDocument file")?;
    let frozen = part("settings.xml").map(|st| frozen_panes(&st)).unwrap_or_default();
    let mut styles = HashMap::new();
    let mut numbers = HashMap::new();
    if let Some(s) = part("styles.xml") {
        collect_styles(&s, &mut styles, &mut numbers);
    }
    collect_styles(&content, &mut styles, &mut numbers);

    let vdefs: HashMap<String, crate::sheet::Validation> = content.all("table:content-validation").iter().filter_map(|v| Some((v.attr("table:name")?.to_string(), validation_def(v)?))).collect();
    let tables: Vec<&Node> = match content.all("office:spreadsheet").first() {
        Some(sp) => sp.kids("table:table").collect(),
        None => content.all("table:table"),
    };
    let mut sheets: Vec<Sheet> = Vec::new();
    let col_widths: HashMap<String, f32> = content
        .all("style:style")
        .iter()
        .filter(|st| st.attr("style:family") == Some("table-column"))
        .filter_map(|st| Some((st.attr("style:name")?.to_string(), length_pt(st.child("style:table-column-properties")?.attr("style:column-width")?)? / POINTS_PER_CHAR)))
        .collect();
    for t in tables {
        let mut sh = Sheet::named(t.attr("table:name").unwrap_or(&format!("Sheet{}", sheets.len() + 1)));
        // Column widths from the column styles (style:column-width), in Excel's character unit.
        let mut col = 0u32;
        for tc in t.all("table:table-column") {
            let n = tc.attr("table:number-columns-repeated").and_then(|v| v.parse::<u32>().ok()).unwrap_or(1).min(1024);
            if let Some(w) = tc.attr("table:style-name").and_then(|sn| col_widths.get(sn)) {
                for k in 0..n {
                    sh.set_col_width(col + k, Some(*w));
                }
            }
            col += n;
            if col > 16384 {
                break;
            }
        }
        let mut r = 0usize;
        // Cells that carry a validation, as (name, row, last row, column, last column).
        let mut vspans: Vec<(String, u32, u32, u32, u32)> = Vec::new();
        for row in t.all("table:table-row") {
            let rep = attr_count(row, "table:number-rows-repeated");
            let mut cells: Vec<(usize, String, CellFmt)> = Vec::new();
            let mut c = 0usize;
            for cell in row.children.iter().filter(|n| n.name == "table:table-cell" || n.name == "table:covered-table-cell") {
                let crep = attr_count(cell, "table:number-columns-repeated");
                if let Some(vn) = cell.attr("table:content-validation-name") {
                    if r < 1_048_576 && c < 16_384 {
                        let (r2, c2) = ((r + rep.min(MAX_ROW_REPEAT) - 1) as u32, (c + crep.min(MAX_COL_REPEAT) - 1) as u32);
                        vspans.push((vn.to_string(), r as u32, r2, c as u32, c2));
                    }
                }
                let (cs, rs) = (attr_count(cell, "table:number-columns-spanned"), attr_count(cell, "table:number-rows-spanned"));
                if cell.name == "table:table-cell" && (cs > 1 || rs > 1) {
                    sh.merges.push([r as u32, c as u32, (r + rs - 1) as u32, (c + cs - 1) as u32]);
                }
                let text = cell_text(cell);
                let mut fmt = cell.attr("table:style-name").map(|n| resolve_fmt(n, &styles, &numbers)).unwrap_or_default();
                if cell.attr("office:value-type") == Some("date") && fmt.num == 0 && crate::numfmt::date_serial(cell.attr("office:date-value").unwrap_or("")).is_some() {
                    fmt.num = 5;
                }
                // A styled empty run of more than a screen is a column- or row-wide format, which the engine cannot represent.
                let keep = !text.is_empty() || (!fmt.is_plain() && crep <= MAX_COL_REPEAT && rep <= MAX_ROW_REPEAT);
                if keep {
                    for k in 0..crep.min(MAX_COL_REPEAT) {
                        cells.push((c + k, text.clone(), fmt));
                    }
                }
                c += crep;
            }
            for k in 0..rep.min(MAX_ROW_REPEAT) {
                for (cc, v, f) in &cells {
                    sh.set((r + k) as u32, *cc as u32, v);
                    if !f.is_plain() {
                        sh.set_fmt((r + k) as u32, *cc as u32, *f);
                    }
                }
                if cells.is_empty() {
                    break;
                }
            }
            r += rep;
        }
        read_cond(t, &styles, &numbers, &mut sh);
        for (name, rect) in validation_rects(vspans) {
            if let Some(v) = vdefs.get(&name) {
                sh.validations.push(crate::sheet::Validation { r1: rect[0], c1: rect[1], r2: rect[2], c2: rect[3], ..v.clone() });
            }
        }
        // Charts: frames whose object is a chart sub-document ("./Object 1").
        for fr in t.all("draw:frame") {
            let Some(href) = fr.child("draw:object").and_then(|o| o.attr("xlink:href")) else { continue };
            let obj = href.trim_start_matches("./").trim_end_matches('/');
            if let Some(chart) = part(&format!("{obj}/content.xml")).and_then(|c| chart_spec(&c)) {
                sh.charts.push(chart);
            }
        }
        if let Some(&(rows, cols)) = frozen.get(&sh.name) {
            sh.freeze_rows = rows;
            sh.freeze_cols = cols;
        }
        sheets.push(sh);
    }
    if let Some(sp) = content.all("office:spreadsheet").first() {
        for db in sp.all("table:database-range") {
            read_filter(db, &mut sheets);
        }
    }
    if sheets.is_empty() {
        sheets.push(Sheet::named("Sheet1"));
    }
    Ok(Workbook { sheets })
}

/// One side of an ODF range address ("Rules.$B$4") as (row, column).
fn odf_cell(a: &str) -> Option<(u32, u32)> {
    let cell = a.rsplit_once('.').map(|(_, c)| c).unwrap_or(a);
    parse_ref(&cell.replace('$', ""))
}

/// Splits "a,b" at the first comma outside quotes.
fn split_args(s: &str) -> (String, String) {
    let mut q = false;
    for (i, ch) in s.char_indices() {
        match ch {
            '"' => q = !q,
            ',' | ';' if !q => return (s[..i].to_string(), s[i + 1..].to_string()),
            _ => {}
        }
    }
    (s.to_string(), String::new())
}

/// A condition operand as LibreOffice writes it: "text" in quotes (inner quotes are not doubled), a number, or an expression.
fn odf_operand(v: &str) -> String {
    let v = v.trim();
    if v.len() >= 2 && v.starts_with('"') && v.ends_with('"') {
        v[1..v.len() - 1].replace("\"\"", "\"")
    } else if v.parse::<f64>().is_ok() {
        v.to_string()
    } else {
        format!("={v}")
    }
}

/// The reverse of `odf_operand`.
fn odf_operand_out(v: &str) -> String {
    if let Some(e) = v.strip_prefix('=') {
        e.to_string()
    } else if v.trim().parse::<f64>().is_ok() {
        v.trim().to_string()
    } else {
        format!("\"{v}\"")
    }
}

/// LibreOffice's conditional formats of a table (calcext:conditional-format with plain conditions).
fn read_cond(t: &Node, styles: &HashMap<String, StyleDef>, numbers: &HashMap<String, u8>, sh: &mut Sheet) {
    for cf in t.all("calcext:conditional-format") {
        let Some(target) = cf.attr("calcext:target-range-address") else { continue };
        let ranges: Vec<[u32; 4]> = target
            .split_whitespace()
            .filter_map(|part| {
                let (a, b) = part.split_once(':').map(|(a, b)| (odf_cell(a), odf_cell(b))).unwrap_or((odf_cell(part), odf_cell(part)));
                let (a, b) = (a?, b?);
                Some([a.0.min(b.0), a.1.min(b.1), a.0.max(b.0), a.1.max(b.1)])
            })
            .collect();
        for c in cf.kids("calcext:condition") {
            let Some(v) = c.attr("calcext:value") else { continue };
            let v = v.trim();
            let (op, v1, v2) = if let Some(a) = v.strip_prefix("not-between(").and_then(|a| a.strip_suffix(')')) {
                let (x, y) = split_args(a);
                (7, odf_operand(&x), odf_operand(&y))
            } else if let Some(a) = v.strip_prefix("between(").and_then(|a| a.strip_suffix(')')) {
                let (x, y) = split_args(a);
                (6, odf_operand(&x), odf_operand(&y))
            } else if let Some(a) = v.strip_prefix("contains-text(").and_then(|a| a.strip_suffix(')')) {
                (8, odf_operand(a), String::new())
            } else if let Some(f) = v.strip_prefix("formula-is(LEN(TRIM(").and_then(|a| a.strip_suffix(')')) {
                match f.rsplit_once("))") {
                    Some((_, "=0")) => (9, String::new(), String::new()),
                    Some((_, ">0")) => (10, String::new(), String::new()),
                    _ => continue,
                }
            } else if v == "is-blank" || v == "is-no-blank" {
                (if v == "is-blank" { 9 } else { 10 }, String::new(), String::new())
            } else {
                let ops = [(">=", 2), ("<=", 3), ("!=", 5), ("<>", 5), (">", 0), ("<", 1), ("=", 4)];
                let Some(&(sym, op)) = ops.iter().find(|(sym, _)| v.starts_with(sym)) else { continue };
                (op, odf_operand(&v[sym.len()..]), String::new())
            };
            let f = c.attr("calcext:apply-style-name").map(|n| resolve_fmt(n, styles, numbers)).unwrap_or_default();
            for r in &ranges {
                sh.cond.push(crate::sheet::CondRule { r1: r[0], c1: r[1], r2: r[2], c2: r[3], op, v1: v1.clone(), v2: v2.clone(), fill: f.fill, color: f.color, bold: f.bold });
            }
        }
    }
}

/// A validation's rule from its ODF condition (its cells are found from the cells that name it).
fn validation_def(v: &Node) -> Option<crate::sheet::Validation> {
    let cond = v.attr("table:condition")?;
    let cond = cond.split_once(':').filter(|(p, _)| !p.contains('(')).map(|(_, c)| c).unwrap_or(cond).trim();
    let em = v.child("table:error-message");
    let mut out = crate::sheet::Validation {
        allow_blank: v.attr("table:allow-empty-cell") == Some("true"),
        error_title: em.and_then(|e| e.attr("table:title")).unwrap_or("").to_string(),
        error: em.map(|e| e.kids("text:p").map(|p| p.text.as_str()).collect::<Vec<_>>().join("\n")).unwrap_or_default(),
        ..Default::default()
    };
    if let Some(a) = cond.strip_prefix("cell-content-is-in-list(").and_then(|a| a.strip_suffix(')')) {
        out.kind = 0;
        if a.trim_start().starts_with('"') {
            let mut q = false;
            let mut cur = String::new();
            for ch in a.chars() {
                match ch {
                    '"' => q = !q,
                    ';' | ',' if !q => out.items.push(std::mem::take(&mut cur)),
                    _ if q => cur.push(ch),
                    _ => {}
                }
            }
            out.items.push(cur);
            out.items.retain(|i| !i.is_empty());
        } else {
            out.v1 = from_odf_formula(&format!("of:={a}"));
        }
        return Some(out);
    }
    // "<type>() and <test>", or a text-length test on its own.
    let (kind, test) = if let Some(t) = cond.strip_prefix("cell-content-is-whole-number() and ") {
        (1, t)
    } else if let Some(t) = cond.strip_prefix("cell-content-is-decimal-number() and ") {
        (2, t)
    } else if cond.starts_with("cell-content-text-length") {
        (3, cond)
    } else {
        return None;
    };
    out.kind = kind;
    let test = test.trim_start_matches("cell-content-text-length").trim_start_matches("cell-content").trim_start_matches("()");
    if let Some(a) = test.strip_prefix("-is-not-between(").and_then(|a| a.strip_suffix(')')) {
        let (x, y) = split_args(a);
        (out.op, out.v1, out.v2) = (7, odf_operand(&x), odf_operand(&y));
    } else if let Some(a) = test.strip_prefix("-is-between(").and_then(|a| a.strip_suffix(')')) {
        let (x, y) = split_args(a);
        (out.op, out.v1, out.v2) = (6, odf_operand(&x), odf_operand(&y));
    } else {
        let ops = [(">=", 2), ("<=", 3), ("!=", 5), ("<>", 5), (">", 0), ("<", 1), ("=", 4)];
        let &(sym, op) = ops.iter().find(|(sym, _)| test.starts_with(sym))?;
        (out.op, out.v1) = (op, odf_operand(&test[sym.len()..]));
    }
    Some(out)
}

/// Rectangles covering the cells that name each validation: runs along a row, then equal runs on consecutive rows joined.
fn validation_rects(spans: Vec<(String, u32, u32, u32, u32)>) -> Vec<(String, [u32; 4])> {
    let mut out: Vec<(String, [u32; 4])> = Vec::new();
    for (name, r1, r2, c1, c2) in spans {
        // Join with the rectangle to the left (same rows) or above (same columns, next row).
        if let Some(e) = out.iter_mut().rev().find(|(n, e)| *n == name && ((e[0] == r1 && e[2] == r2 && e[3] + 1 == c1) || (e[1] == c1 && e[3] == c2 && e[2] + 1 == r1))) {
            if e.1[0] == r1 && e.1[2] == r2 && e.1[3] + 1 == c1 { e.1[3] = c2 } else { e.1[2] = r2 }
            continue;
        }
        out.push((name, [r1, c1, r2, c2]));
    }
    // Rows that were joined into runs one row at a time can now join vertically.
    let mut merged: Vec<(String, [u32; 4])> = Vec::new();
    for (n, e) in out {
        if let Some(m) = merged.iter_mut().find(|(mn, m)| *mn == n && m[1] == e[1] && m[3] == e[3] && m[2] + 1 == e[0]) {
            m.1[2] = e[2];
        } else {
            merged.push((n, e));
        }
    }
    merged
}

/// The content-validations element for the workbook; validations are named val1, val2… in sheet order.
fn validations_xml(wb: &Workbook) -> String {
    let mut sb = String::new();
    let mut k = 0;
    for s in &wb.sheets {
        let n = odf_sheet_name(&s.name);
        for v in &s.validations {
            k += 1;
            let num = |x: &str| odf_operand_out(x);
            let test = match v.op {
                6 => format!("-is-between({},{})", num(&v.v1), num(&v.v2)),
                7 => format!("-is-not-between({},{})", num(&v.v1), num(&v.v2)),
                op => format!("(){}{}", [">", "<", ">=", "<=", "=", "!="][(op as usize).min(5)], num(&v.v1)),
            };
            let cond = match v.kind {
                0 if v.v1.starts_with('=') => format!("of:cell-content-is-in-list({})", to_odf_formula(&v.v1).trim_start_matches("of:=")),
                0 => format!("of:cell-content-is-in-list({})", v.items.iter().map(|i| format!("\"{}\"", i.replace('"', "\"\""))).collect::<Vec<_>>().join(";")),
                1 => format!("of:cell-content-is-whole-number() and cell-content{test}"),
                2 => format!("of:cell-content-is-decimal-number() and cell-content{test}"),
                _ => format!("of:cell-content-text-length{test}"),
            };
            sb += &format!(
                "<table:content-validation table:name=\"val{k}\" table:condition=\"{}\" table:allow-empty-cell=\"{}\"{} table:base-cell-address=\"{n}.{}\"><table:error-message table:message-type=\"stop\" table:display=\"true\"{}>{}</table:error-message></table:content-validation>",
                esc(&cond), v.allow_blank, if v.kind == 0 { " table:display-list=\"unsorted\"" } else { "" }, ref_name(v.r1, v.c1),
                if v.error_title.is_empty() { String::new() } else { format!(" table:title=\"{}\"", esc(&v.error_title)) },
                v.error.lines().map(|l| format!("<text:p>{}</text:p>", esc(l))).collect::<String>()
            );
        }
    }
    if sb.is_empty() { sb } else { format!("<table:content-validations>{sb}</table:content-validations>") }
}

/// The conditional formats of sheet [s] as LibreOffice writes them; their styles are VCond{n}, numbered from [base] across the book.
fn cond_xml(s: &Sheet, base: usize) -> String {
    if s.cond.is_empty() {
        return String::new();
    }
    let n = odf_sheet_name(&s.name);
    let mut sb = String::from("<calcext:conditional-formats>");
    for (i, cr) in s.cond.iter().enumerate() {
        let tl = ref_name(cr.r1, cr.c1);
        let value = match cr.op {
            0..=5 => format!("{}{}", [">", "<", ">=", "<=", "=", "!="][cr.op as usize], odf_operand_out(&cr.v1)),
            6 => format!("between({},{})", odf_operand_out(&cr.v1), odf_operand_out(&cr.v2)),
            7 => format!("not-between({},{})", odf_operand_out(&cr.v1), odf_operand_out(&cr.v2)),
            8 => format!("contains-text(\"{}\")", cr.v1),
            9 => format!("formula-is(LEN(TRIM([.{tl}]))=0)"),
            _ => format!("formula-is(LEN(TRIM([.{tl}]))>0)"),
        };
        sb += &format!(
            "<calcext:conditional-format calcext:target-range-address=\"{n}.{tl}:{n}.{}\"><calcext:condition calcext:apply-style-name=\"VCond{}\" calcext:value=\"{}\" calcext:base-cell-address=\"{n}.{tl}\"/></calcext:conditional-format>",
            ref_name(cr.r2, cr.c2), base + i + 1, esc(&value)
        );
    }
    sb + "</calcext:conditional-formats>"
}

/// The named cell styles that conditional formats apply (office:styles in styles.xml).
fn cond_styles(wb: &Workbook) -> Option<String> {
    let rules: Vec<&crate::sheet::CondRule> = wb.sheets.iter().flat_map(|s| s.cond.iter()).collect();
    if rules.is_empty() {
        return None;
    }
    let mut st = String::new();
    for (i, cr) in rules.iter().enumerate() {
        st += &format!("<style:style style:name=\"VCond{}\" style:family=\"table-cell\">", i + 1);
        if cr.fill != 0 {
            st += &format!("<style:table-cell-properties fo:background-color=\"#{:06x}\"/>", cr.fill & 0xFF_FFFF);
        }
        if cr.color != 0 || cr.bold {
            st += "<style:text-properties";
            if cr.color != 0 {
                st += &format!(" fo:color=\"#{:06x}\"", cr.color & 0xFF_FFFF);
            }
            if cr.bold {
                st += " fo:font-weight=\"bold\"";
            }
            st += "/>";
        }
        st += "</style:style>";
    }
    Some(format!("{HDR}<office:document-styles {NS}><office:styles>{st}</office:styles></office:document-styles>"))
}

/// Sheet name before the "." of an ODF cell address ("'My data'.A1" gives "My data").
fn odf_address_sheet(a: &str) -> Option<String> {
    let (name, _) = a.rsplit_once('.')?;
    let name = name.trim_start_matches('$');
    Some(match name.strip_prefix('\'').and_then(|n| n.strip_suffix('\'')) {
        Some(q) => q.replace("''", "'"),
        None => name.to_string(),
    })
}

/// An AutoFilter from a database range with filter buttons: "=" conditions (and their filter-set-item lists) per column, as the
/// values left shown. Conditions with other operators cannot be represented and are dropped, which shows those rows.
fn read_filter(db: &Node, sheets: &mut [Sheet]) {
    if db.attr("table:display-filter-buttons") != Some("true") {
        return;
    }
    let Some(addr) = db.attr("table:target-range-address") else { return };
    let Some((r1, c1, _, c2)) = odf_range(addr) else { return };
    let first = addr.split(':').next().unwrap_or(addr);
    let Some(sh) = odf_address_sheet(first).and_then(|n| sheets.iter_mut().find(|s| s.name == n)) else { return };
    let mut f = crate::sheet::AutoFilter { row: r1, c1, c2, cols: Vec::new() };
    for cond in db.all("table:filter-condition") {
        if cond.attr("table:operator").unwrap_or("=") != "=" {
            continue;
        }
        let Some(field) = cond.attr("table:field-number").and_then(|v| v.parse::<u32>().ok()) else { continue };
        let items: Vec<String> = cond.kids("table:filter-set-item").filter_map(|i| i.attr("table:value").map(str::to_string)).collect();
        let vals = if items.is_empty() { vec![cond.attr("table:value").unwrap_or("").to_string()] } else { items };
        let col = c1 + field;
        match f.cols.iter_mut().find(|e| e.0 == col) {
            Some(e) => e.1.extend(vals.into_iter().filter(|v| !e.1.contains(v)).collect::<Vec<_>>()),
            None => f.cols.push((col, vals)),
        }
    }
    sh.filter = Some(f);
}

/// The database ranges of the sheets that have a filter (LibreOffice's anonymous sheet ranges, one per sheet).
fn database_ranges(wb: &Workbook) -> String {
    let mut sb = String::new();
    for (i, s) in wb.sheets.iter().enumerate() {
        let Some(f) = &s.filter else { continue };
        let last = s.rows().max(f.row + 1) - 1;
        let n = odf_sheet_name(&s.name);
        sb += &format!(
            "<table:database-range table:name=\"__Anonymous_Sheet_DB__{i}\" table:target-range-address=\"{n}.{}:{n}.{}\" table:display-filter-buttons=\"true\">",
            esc(&ref_name(f.row, f.c1)), esc(&ref_name(last, f.c2))
        );
        if !f.cols.is_empty() {
            sb += "<table:filter>";
            if f.cols.len() > 1 {
                sb += "<table:filter-and>";
            }
            for (c, vals) in &f.cols {
                let field = c.saturating_sub(f.c1);
                let first = vals.first().map(String::as_str).unwrap_or("");
                sb += &format!("<table:filter-condition table:field-number=\"{field}\" table:value=\"{}\" table:operator=\"=\">", esc(first));
                if vals.len() > 1 {
                    for v in vals {
                        sb += &format!("<table:filter-set-item table:value=\"{}\"/>", esc(v));
                    }
                }
                sb += "</table:filter-condition>";
            }
            if f.cols.len() > 1 {
                sb += "</table:filter-and>";
            }
            sb += "</table:filter>";
        }
        sb += "</table:database-range>";
    }
    if sb.is_empty() { sb } else { format!("<table:database-ranges>{sb}</table:database-ranges>") }
}

// ------------------------------------------------------------------ writing

const HDR: &str = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
const NS: &str = "xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" \
xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\" \
xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\" xmlns:number=\"urn:oasis:names:tc:opendocument:xmlns:datastyle:1.0\" xmlns:of=\"urn:oasis:names:tc:opendocument:xmlns:of:1.2\" \
xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\" xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\" \
xmlns:xlink=\"http://www.w3.org/1999/xlink\" xmlns:calcext=\"urn:org:documentfoundation:names:experimental:calc:xmlns:calcext:1.0\" office:version=\"1.2\"";

/// Text of one paragraph as ODF: runs of spaces and tabs are written explicitly because ODF collapses white space.
fn paragraph(line: &str) -> String {
    let chars: Vec<char> = line.chars().collect();
    let mut s = String::from("<text:p>");
    let mut i = 0;
    while i < chars.len() {
        match chars[i] {
            ' ' => {
                let n = chars[i..].iter().take_while(|&&c| c == ' ').count();
                let edge = i == 0 || i + n == chars.len();
                if edge {
                    s += &format!("<text:s text:c=\"{n}\"/>");
                } else {
                    s.push(' ');
                    if n > 1 {
                        s += &format!("<text:s text:c=\"{}\"/>", n - 1);
                    }
                }
                i += n;
            }
            '\t' => {
                s += "<text:tab/>";
                i += 1;
            }
            c if c.is_control() && c != '\u{85}' => i += 1, // not allowed in XML 1.0
            c => {
                let mut b = [0u8; 4];
                s += &esc(c.encode_utf8(&mut b));
                i += 1;
            }
        }
    }
    s + "</text:p>"
}

fn paragraphs(text: &str) -> String {
    text.split('\n').map(|l| paragraph(l.strip_suffix('\r').unwrap_or(l))).collect()
}

fn number_style_xml(code: u8) -> String {
    let name = format!("N{code}");
    match code {
        1 => format!("<number:number-style style:name=\"{name}\"><number:number number:decimal-places=\"2\" number:min-integer-digits=\"1\"/></number:number-style>"),
        2 => format!("<number:percentage-style style:name=\"{name}\"><number:number number:decimal-places=\"0\" number:min-integer-digits=\"1\"/><number:text>%</number:text></number:percentage-style>"),
        3 => format!("<number:number-style style:name=\"{name}\"><number:number number:decimal-places=\"0\" number:min-integer-digits=\"1\" number:grouping=\"true\"/></number:number-style>"),
        5 => format!("<number:date-style style:name=\"{name}\"><number:year number:style=\"long\"/><number:text>-</number:text><number:month number:style=\"long\"/><number:text>-</number:text><number:day number:style=\"long\"/></number:date-style>"),
        _ => format!("<number:number-style style:name=\"{name}\"><number:number number:decimal-places=\"2\" number:min-integer-digits=\"1\" number:grouping=\"true\"/></number:number-style>"),
    }
}

fn cell_style_xml(name: &str, f: &CellFmt) -> String {
    let mut s = format!("<style:style style:name=\"{name}\" style:family=\"table-cell\"");
    if f.num != 0 {
        s += &format!(" style:data-style-name=\"N{}\"", f.num.min(5));
    }
    s.push('>');
    if f.fill != 0 {
        s += &format!("<style:table-cell-properties fo:background-color=\"#{:06X}\"/>", f.fill & 0x00FF_FFFF);
    }
    if f.align != 0 {
        s += &format!("<style:paragraph-properties fo:text-align=\"{}\"/>", ["start", "start", "center", "end"][(f.align as usize).min(3)]);
    }
    if f.bold || f.italic || f.underline || f.color != 0 {
        s += &format!(
            "<style:text-properties{}{}{}{}/>",
            if f.bold { " fo:font-weight=\"bold\"" } else { "" },
            if f.italic { " fo:font-style=\"italic\"" } else { "" },
            if f.underline { " style:text-underline-style=\"solid\" style:text-underline-width=\"auto\" style:text-underline-color=\"font-color\"" } else { "" },
            if f.color != 0 { format!(" fo:color=\"#{:06X}\"", f.color & 0x00FF_FFFF) } else { String::new() }
        );
    }
    s + "</style:style>"
}

fn repeated(tag: &str, n: u32) -> String {
    match n {
        0 => String::new(),
        1 => format!("<table:{tag}/>"),
        _ => format!("<table:{tag} table:number-{}-repeated=\"{n}\"/>", if tag == "table-cell" { "columns" } else { "rows" }),
    }
}

fn cell_xml(s: &Sheet, book: &[Sheet], r: u32, c: u32, style_of: &HashMap<CellFmt, usize>) -> String {
    let raw = s.raw(r, c);
    let fmt = s.fmt_of(r, c);
    let style = match style_of.get(&fmt) {
        Some(i) => format!(" table:style-name=\"ce{i}\""),
        None => String::new(),
    };
    if raw.is_empty() {
        return format!("<table:table-cell{style}/>");
    }
    let formula = if raw.starts_with('=') { format!(" table:formula=\"{}\"", esc(&to_odf_formula(&raw))) } else { String::new() };
    match s.value_in(r, c, book) {
        Value::Number(n) if n.is_finite() => {
            if fmt.num == 5 {
                if let Some(d) = crate::numfmt::date_text(n) {
                    return format!("<table:table-cell{style}{formula} office:value-type=\"date\" office:date-value=\"{d}\">{}</table:table-cell>", paragraph(&d));
                }
            }
            let ty = if fmt.num == 2 { "percentage" } else { "float" };
            format!("<table:table-cell{style}{formula} office:value-type=\"{ty}\" office:value=\"{n}\">{}</table:table-cell>", paragraph(&s.shown_in(r, c, book)))
        }
        Value::Bool(b) => format!(
            "<table:table-cell{style}{formula} office:value-type=\"boolean\" office:boolean-value=\"{b}\">{}</table:table-cell>",
            paragraph(if b { "TRUE" } else { "FALSE" })
        ),
        v => {
            let text = match v {
                Value::Text(t) => t,
                other => other.display(),
            };
            format!("<table:table-cell{style}{formula} office:value-type=\"string\">{}</table:table-cell>", paragraphs(&text))
        }
    }
}

/// "Sheet1.$B$2:.$B$4", "'My data'.B2:'My data'.B4" or "C.B1" as (r1, c1, r2, c2); the sheet names are not checked.
fn odf_range(v: &str) -> Option<(u32, u32, u32, u32)> {
    let cell = |part: &str| -> Option<(u32, u32)> {
        let p = part.rsplit('.').next()?.replace('$', "");
        parse_ref(&p)
    };
    let (a, b) = match v.split_once(':') {
        Some((a, b)) => (a, b),
        None => (v, v),
    };
    let (r1, c1) = cell(a)?;
    let (r2, c2) = cell(b)?;
    Some((r1.min(r2), c1.min(c2), r1.max(r2), c1.max(c2)))
}

/// A chart sub-document as a [ChartSpec]: the kind from chart:class (and chart:vertical for bars), the range from the series.
fn chart_spec(doc: &Node) -> Option<ChartSpec> {
    let chart = doc.all("chart:chart").into_iter().next()?;
    let vertical = doc.all("style:chart-properties").iter().any(|p| p.attr("chart:vertical") == Some("true"));
    let kind = match chart.attr("chart:class")? {
        "chart:bar" => if vertical { 3 } else { 0 },
        "chart:line" => 1,
        "chart:circle" => 2,
        "chart:area" => 4,
        "chart:ring" => 5,
        _ => return None,
    };
    let series = chart.all("chart:series");
    let vals: Vec<(u32, u32, u32, u32)> = series.iter().filter_map(|s| s.attr("chart:values-cell-range-address").and_then(odf_range)).collect();
    let first = *vals.first()?;
    let header = series.first().and_then(|s| s.attr("chart:label-cell-address")).is_some();
    let cats = chart.all("chart:categories").first().and_then(|c| c.attr("table:cell-range-address")).and_then(odf_range);
    let title = chart.child("chart:title").map(|t| t.all("text:p").iter().map(|p| ptext(p)).collect::<Vec<_>>().join(" ")).unwrap_or_default();
    Some(ChartSpec {
        kind,
        r1: if header { first.0.saturating_sub(1) } else { first.0 },
        c1: cats.map(|c| c.1).unwrap_or(first.1),
        r2: first.2,
        c2: vals.iter().map(|v| v.3).max().unwrap_or(first.3),
        header,
        title,
    })
}

/// A sheet name as written before "." in an ODF range: quoted when it is not a plain word.
fn odf_sheet_name(name: &str) -> String {
    if !name.is_empty() && name.chars().all(|c| c.is_alphanumeric() || c == '_') {
        name.to_string()
    } else {
        format!("'{}'", name.replace('\'', "''"))
    }
}

/// The chart sub-document of a [ChartSpec] on sheet [name]: ranges only (the office suite reads the numbers from the sheet).
fn chart_object(name: &str, ch: &ChartSpec) -> String {
    let sn = odf_sheet_name(name);
    let rng = |r1: u32, c1: u32, r2: u32, c2: u32| format!("{sn}.{}:{sn}.{}", ref_name(r1, c1), ref_name(r2, c2));
    let first = ch.r1 + u32::from(ch.header);
    let multi = ch.c2 > ch.c1;
    let cols: Vec<u32> = if multi { (ch.c1 + 1..=ch.c2).collect() } else { vec![ch.c1] };
    let one = ch.kind == 2 || ch.kind == 5;   // a pie or doughnut shows one series
    let class = match ch.kind { 1 => "chart:line", 2 => "chart:circle", 4 => "chart:area", 5 => "chart:ring", _ => "chart:bar" };
    let mut series = String::new();
    for &c in cols.iter().take(if one { 1 } else { usize::MAX }) {
        let label = if ch.header { format!(" chart:label-cell-address=\"{}\"", rng(ch.r1, c, ch.r1, c)) } else { String::new() };
        // A doughnut's series is a circle inside a ring chart (as LibreOffice writes it; a "ring" series loses its data).
        let sclass = if ch.kind == 5 { "chart:circle" } else { class };
        series += &format!("<chart:series chart:values-cell-range-address=\"{}\"{label} chart:class=\"{sclass}\"/>", rng(first, c, ch.r2, c));
    }
    let cats = if multi { format!("<chart:categories table:cell-range-address=\"{}\"/>", rng(first, ch.c1, ch.r2, ch.c1)) } else { String::new() };
    // The categories ride on the x axis, for pies and doughnuts too (LibreOffice writes it the same way and hides it).
    let axes = format!("<chart:axis chart:dimension=\"x\" chart:name=\"primary-x\">{cats}</chart:axis><chart:axis chart:dimension=\"y\" chart:name=\"primary-y\"/>");
    let title = if ch.title.is_empty() { String::new() } else { format!("<chart:title><text:p>{}</text:p></chart:title>", esc(&ch.title)) };
    let labels = if ch.header { if multi { "both" } else { "row" } } else if multi { "column" } else { "none" };
    format!(
        "{HDR}<office:document-content xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" xmlns:chart=\"urn:oasis:names:tc:opendocument:xmlns:chart:1.0\" \
xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\" \
xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" office:version=\"1.2\">\
<office:automatic-styles><style:style style:name=\"pa\" style:family=\"chart\"><style:chart-properties chart:vertical=\"{}\"/></style:style></office:automatic-styles>\
<office:body><office:chart><chart:chart svg:width=\"13cm\" svg:height=\"7.5cm\" chart:class=\"{class}\">{title}<chart:legend chart:legend-position=\"bottom\"/>\
<chart:plot-area chart:style-name=\"pa\" table:cell-range-address=\"{}\" chart:data-source-has-labels=\"{labels}\">{axes}{series}</chart:plot-area></chart:chart></office:chart></office:body></office:document-content>",
        ch.kind == 3,
        rng(ch.r1, ch.c1, ch.r2, ch.c2)
    )
}

/// The frames of a sheet's charts (objects [first] onwards), side by side to the right of the data, as table:shapes.
fn chart_frames(name: &str, charts: &[ChartSpec], first: usize, data_cols: u32) -> String {
    if charts.is_empty() {
        return String::new();
    }
    let x0 = (data_cols as f32 + 1.0) * 2.258;
    let mut s = String::from("<table:shapes>");
    for (k, ch) in charts.iter().enumerate() {
        let sn = odf_sheet_name(name);
        let ranges = format!("{sn}.{}:{sn}.{}", ref_name(ch.r1, ch.c1), ref_name(ch.r2, ch.c2));
        s += &format!("<draw:frame draw:name=\"Chart {}\" svg:width=\"13cm\" svg:height=\"7.5cm\" svg:x=\"{:.2}cm\" svg:y=\"{:.2}cm\" draw:z-index=\"{k}\">\
<draw:object draw:notify-on-update-of-ranges=\"{ranges}\" xlink:href=\"./Object {}\" xlink:type=\"simple\" xlink:show=\"embed\" xlink:actuate=\"onLoad\"/></draw:frame>",
            first + k, x0, 0.5 + k as f32 * 8.0, first + k);
    }
    s + "</table:shapes>"
}

/// Frozen panes per sheet name from settings.xml: view settings, Tables, one entry per sheet; split mode 2 is "frozen",
/// HorizontalSplitPosition counts columns and VerticalSplitPosition rows.
fn frozen_panes(settings: &Node) -> HashMap<String, (u32, u32)> {
    let mut out = HashMap::new();
    for map in settings.all("config:config-item-map-named").iter().filter(|m| m.attr("config:name") == Some("Tables")) {
        for entry in map.kids("config:config-item-map-entry") {
            let Some(name) = entry.attr("config:name") else { continue };
            let item = |n: &str| entry.kids("config:config-item").find(|i| i.attr("config:name") == Some(n)).and_then(|i| i.text.trim().parse::<u32>().ok()).unwrap_or(0);
            let cols = if item("HorizontalSplitMode") == 2 { item("HorizontalSplitPosition") } else { 0 };
            let rows = if item("VerticalSplitMode") == 2 { item("VerticalSplitPosition") } else { 0 };
            if rows > 0 || cols > 0 {
                out.insert(name.to_string(), (rows, cols));
            }
        }
    }
    out
}

/// settings.xml with the frozen panes of every sheet that has them (the view settings LibreOffice reads).
fn settings_xml(wb: &Workbook) -> Option<String> {
    let frozen: Vec<&Sheet> = wb.sheets.iter().filter(|s| s.freeze_rows > 0 || s.freeze_cols > 0).collect();
    if frozen.is_empty() {
        return None;
    }
    let item = |n: &str, t: &str, v: u32| format!("<config:config-item config:name=\"{n}\" config:type=\"{t}\">{v}</config:config-item>");
    let mut tables = String::new();
    for s in frozen {
        let (r, c) = (s.freeze_rows, s.freeze_cols);
        tables += &format!("<config:config-item-map-entry config:name=\"{}\">", esc(&s.name));
        tables += &item("HorizontalSplitMode", "short", if c > 0 { 2 } else { 0 });
        tables += &item("VerticalSplitMode", "short", if r > 0 { 2 } else { 0 });
        tables += &item("HorizontalSplitPosition", "int", c);
        tables += &item("VerticalSplitPosition", "int", r);
        tables += &item("ActiveSplitRange", "short", if r > 0 { 2 } else { 3 });
        tables += &item("PositionLeft", "int", 0);
        tables += &item("PositionRight", "int", c);
        tables += &item("PositionTop", "int", 0);
        tables += &item("PositionBottom", "int", r);
        tables += "</config:config-item-map-entry>";
    }
    Some(format!("{HDR}<office:document-settings xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" xmlns:config=\"urn:oasis:names:tc:opendocument:xmlns:config:1.0\" office:version=\"1.2\"><office:settings><config:config-item-set config:name=\"ooo:view-settings\"><config:config-item-map-indexed config:name=\"Views\"><config:config-item-map-entry><config:config-item config:name=\"ViewId\" config:type=\"string\">view1</config:config-item><config:config-item-map-named config:name=\"Tables\">{tables}</config:config-item-map-named></config:config-item-map-entry></config:config-item-map-indexed></config:config-item-set></office:settings></office:document-settings>"))
}

/// Points per character of column width (Excel's default 8.43 characters is 64 px = 48 pt).
const POINTS_PER_CHAR: f32 = 5.69;

/// A length such as "2.258cm", "0.889in", "64pt" or "16mm" in points.
fn length_pt(v: &str) -> Option<f32> {
    let v = v.trim();
    let (num, mul) = if let Some(n) = v.strip_suffix("cm") { (n, 28.3465) } else if let Some(n) = v.strip_suffix("mm") { (n, 2.83465) }
        else if let Some(n) = v.strip_suffix("in") { (n, 72.0) } else if let Some(n) = v.strip_suffix("pt") { (n, 1.0) } else if let Some(n) = v.strip_suffix("pc") { (n, 12.0) } else { return None };
    num.trim().parse::<f32>().ok().map(|x| x * mul).filter(|x| *x > 0.0)
}

/// Column style name for a width in characters ("cw" + hundredths of a character), shared by every sheet that uses it.
fn col_style(w: f32) -> String {
    format!("cw{}", (w * 100.0).round() as u32)
}

fn table_xml(s: &Sheet, book: &[Sheet], style_of: &HashMap<CellFmt, usize>, first_object: usize, cond_base: usize, val_base: usize) -> String {
    let fmt_rows = s.fmt_entries().iter().map(|e| e.0 + 1).max().unwrap_or(0);
    let fmt_cols = s.fmt_entries().iter().map(|e| e.1 + 1).max().unwrap_or(0);
    let max_r = s.rows().max(fmt_rows);
    let max_c = s.cols().max(fmt_cols);
    let mut sb = format!("<table:table table:name=\"{}\">", esc(&s.name));
    sb += &chart_frames(&s.name, &s.charts, first_object, max_c);
    let widths = s.col_width_entries();
    if !widths.is_empty() {
        // One table-column per column up to the last sized one; default-width columns use the default style.
        let last = widths.last().map(|e| e.0).unwrap_or(0);
        for c in 0..=last {
            match s.col_width(c) {
                Some(w) => sb += &format!("<table:table-column table:style-name=\"{}\"/>", col_style(w)),
                None => sb += "<table:table-column/>",
            }
        }
    }
    let mut empty_rows = 0u32;
    let max_r = max_r.max(s.merges.iter().map(|m| m[2] + 1).max().unwrap_or(0));
    // Validated cells are written even when empty, so each can name its validation. A range far past the data (a whole column, say)
    // is cut 200 rows / 50 columns past it: ODF has no other way to say "this whole column", and a million empty cells helps no one.
    let vals: Vec<(usize, [u32; 4])> = s.validations.iter().enumerate()
        .map(|(i, v)| (val_base + i + 1, [v.r1, v.c1, v.r2.min(max_r.max(v.r1 + 1) + 199), v.c2.min(max_c.max(v.c1 + 1) + 49)]))
        .collect();
    let max_r = max_r.max(vals.iter().map(|v| v.1[2] + 1).max().unwrap_or(0));
    let val_at = |r: u32, c: u32| vals.iter().find(|v| r >= v.1[0] && r <= v.1[2] && c >= v.1[1] && c <= v.1[3]).map(|v| v.0);
    let covered = |r: u32, c: u32| s.merges.iter().any(|m| r >= m[0] && r <= m[2] && c >= m[1] && c <= m[3] && (r, c) != (m[0], m[1]));
    let used = s.used_cells();
    for r in 0..max_r {
        // Last column that holds something (or ends a merged range), so empty tails are not written.
        let merged_end = s.merges.iter().filter(|m| r >= m[0] && r <= m[2]).map(|m| m[3]).chain(vals.iter().filter(|v| r >= v.1[0] && r <= v.1[2]).map(|v| v.1[3])).max();
        let row_cols: &[u32] = used.get(&r).map(|v| v.as_slice()).unwrap_or(&[]);
        let last = row_cols.iter().rev().copied().find(|&c| c < max_c && (!s.raw(r, c).is_empty() || !s.fmt_of(r, c).is_plain())).max(merged_end);
        let shown = s.row_visible(r);
        let Some(last) = last else {
            if shown {
                empty_rows += 1;
            } else {
                // A filtered-out empty row is written on its own so it can carry its visibility.
                sb += &repeated("table-row", empty_rows);
                empty_rows = 0;
                sb += "<table:table-row table:visibility=\"filter\"><table:table-cell/></table:table-row>";
            }
            continue;
        };
        sb += &repeated("table-row", empty_rows);
        empty_rows = 0;
        sb += if shown { "<table:table-row>" } else { "<table:table-row table:visibility=\"filter\">" };
        // Only the columns that hold something or belong to a merged range are visited; the runs between them are written as repeats.
        let mut cand: Vec<u32> = row_cols.iter().copied().filter(|&c| c <= last).collect();
        for m in s.merges.iter().filter(|m| r >= m[0] && r <= m[2]) {
            cand.extend(m[1]..=m[3].min(last));
        }
        for v in vals.iter().filter(|v| r >= v.1[0] && r <= v.1[2]) {
            cand.extend(v.1[1]..=v.1[3].min(last));
        }
        cand.sort_unstable();
        cand.dedup();
        let mut next = 0u32;
        for c in cand {
            let anchor = s.merges.iter().find(|m| (m[0], m[1]) == (r, c));
            let hidden = covered(r, c);
            let val = val_at(r, c);
            if s.raw(r, c).is_empty() && s.fmt_of(r, c).is_plain() && anchor.is_none() && !hidden && val.is_none() {
                continue;
            }
            sb += &repeated("table-cell", c - next);
            next = c + 1;
            if hidden {
                sb += "<table:covered-table-cell/>";
                continue;
            }
            let mut cell = cell_xml(s, book, r, c, style_of);
            if let Some(k) = val {
                cell = cell.replacen("<table:table-cell", &format!("<table:table-cell table:content-validation-name=\"val{k}\""), 1);
            }
            match anchor {
                // The anchor of a merged range says how many columns and rows it spans.
                Some(m) => sb += &cell.replacen("<table:table-cell", &format!("<table:table-cell table:number-columns-spanned=\"{}\" table:number-rows-spanned=\"{}\"", m[3] - m[1] + 1, m[2] - m[0] + 1), 1),
                None => sb += &cell,
            }
        }
        sb += "</table:table-row>";
    }
    if max_r == 0 {
        sb += "<table:table-row><table:table-cell/></table:table-row>";
    } else if empty_rows > 0 && empty_rows == max_r {
        sb += &repeated("table-row", empty_rows);
    }
    sb + &cond_xml(s, cond_base) + "</table:table>"
}

/// Writes an .ods file.
pub fn write(wb: &Workbook) -> Result<Vec<u8>, String> {
    let mut fmts: Vec<CellFmt> = Vec::new();
    for s in &wb.sheets {
        for (_, _, f) in s.fmt_entries() {
            if !fmts.contains(&f) {
                fmts.push(f);
            }
        }
    }
    let style_of: HashMap<CellFmt, usize> = fmts.iter().enumerate().map(|(i, f)| (*f, i + 1)).collect();
    let mut auto = String::new();
    let mut seen = HashSet::new();
    for sh in &wb.sheets {
        for (_, w) in sh.col_width_entries() {
            let name = col_style(w);
            if seen.insert(name.clone()) {
                auto += &format!("<style:style style:name=\"{name}\" style:family=\"table-column\"><style:table-column-properties style:column-width=\"{:.3}pt\"/></style:style>", w * POINTS_PER_CHAR);
            }
        }
    }
    for code in 1..=5u8 {
        if fmts.iter().any(|f| f.num.min(5) == code && f.num != 0) {
            auto += &number_style_xml(code);
        }
    }
    for (i, f) in fmts.iter().enumerate() {
        auto += &cell_style_xml(&format!("ce{}", i + 1), f);
    }
    let mut body = String::new();
    if wb.sheets.is_empty() {
        body += &table_xml(&Sheet::named("Sheet1"), &[], &style_of, 1, 0, 0);
    }
    // Chart sub-documents, numbered across the workbook ("Object 1", "Object 2"...).
    let mut objects: Vec<String> = Vec::new();
    let mut cond_base = 0;
    let mut val_base = 0;
    for s in &wb.sheets {
        body += &table_xml(s, &wb.sheets, &style_of, objects.len() + 1, cond_base, val_base);
        cond_base += s.cond.len();
        val_base += s.validations.len();
        for ch in &s.charts {
            objects.push(chart_object(&s.name, ch));
        }
    }
    let content = format!("{HDR}<office:document-content {NS}><office:automatic-styles>{auto}</office:automatic-styles><office:body><office:spreadsheet>{}{body}{}</office:spreadsheet></office:body></office:document-content>", validations_xml(wb), database_ranges(wb));
    let settings = settings_xml(wb);
    let styles_part = cond_styles(wb);
    let manifest = format!(
        "{HDR}<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\" manifest:version=\"1.2\"><manifest:file-entry manifest:full-path=\"/\" manifest:media-type=\"{MIME}\"/><manifest:file-entry manifest:full-path=\"content.xml\" manifest:media-type=\"text/xml\"/>{}</manifest:manifest>",
        if settings.is_some() { "<manifest:file-entry manifest:full-path=\"settings.xml\" manifest:media-type=\"text/xml\"/>".to_string() } else { String::new() } +
            if styles_part.is_some() { "<manifest:file-entry manifest:full-path=\"styles.xml\" manifest:media-type=\"text/xml\"/>" } else { "" } +
            &(1..=objects.len()).map(|k| format!("<manifest:file-entry manifest:full-path=\"Object {k}/\" manifest:media-type=\"application/vnd.oasis.opendocument.chart\"/><manifest:file-entry manifest:full-path=\"Object {k}/content.xml\" manifest:media-type=\"text/xml\"/>")).collect::<String>()
    );

    let mut z = zip::ZipWriter::new(Cursor::new(Vec::new()));
    let stored = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored);
    let deflated = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Deflated);
    // The mimetype entry comes first and is not compressed, so file(1) and office suites can recognise the package.
    z.start_file("mimetype", stored).map_err(|e| e.to_string())?;
    z.write_all(MIME.as_bytes()).map_err(|e| e.to_string())?;
    z.start_file("META-INF/manifest.xml", deflated).map_err(|e| e.to_string())?;
    z.write_all(manifest.as_bytes()).map_err(|e| e.to_string())?;
    z.start_file("content.xml", deflated).map_err(|e| e.to_string())?;
    z.write_all(content.as_bytes()).map_err(|e| e.to_string())?;
    if let Some(st) = styles_part {
        z.start_file("styles.xml", deflated).map_err(|e| e.to_string())?;
        z.write_all(st.as_bytes()).map_err(|e| e.to_string())?;
    }
    if let Some(st) = settings {
        z.start_file("settings.xml", deflated).map_err(|e| e.to_string())?;
        z.write_all(st.as_bytes()).map_err(|e| e.to_string())?;
    }
    for (k, obj) in objects.iter().enumerate() {
        z.start_file(format!("Object {}/content.xml", k + 1), deflated).map_err(|e| e.to_string())?;
        z.write_all(obj.as_bytes()).map_err(|e| e.to_string())?;
    }
    Ok(z.finish().map_err(|e| e.to_string())?.into_inner())
}
