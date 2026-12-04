//! XLSX reading and writing (port of the Kotlin `Xlsx` codec): values, formulas, shared/inline strings, booleans,
//! cell formats (bold, italic, alignment, number format, solid fill) and simple column / line / pie charts.
//! Everything else in a loaded file (other chart kinds, conditional formats, images…) is not kept when the workbook is saved again.

use crate::refs::{col_name, parse_ref, ref_name};
use crate::sheet::{CellFmt, ChartSpec, Sheet};
use crate::value::{parse_number, Value};
use crate::xml::{self, esc, Node};
use std::collections::HashMap;
use std::io::{Cursor, Read, Write};

/// An ordered list of sheets.
pub struct Workbook {
    pub sheets: Vec<Sheet>,
}

const MAX_PART: u64 = 512 * 1024 * 1024; // guards against zip bombs

struct Pkg<'a> {
    zip: zip::ZipArchive<Cursor<&'a [u8]>>,
}

impl Pkg<'_> {
    fn get(&mut self, name: &str) -> Option<Vec<u8>> {
        let f = self.zip.by_name(name).ok()?;
        let mut v = Vec::new();
        f.take(MAX_PART).read_to_end(&mut v).ok()?;
        Some(v)
    }

    fn xml(&mut self, name: &str) -> Option<Node> {
        self.get(name).and_then(|b| xml::parse(&b).ok())
    }
}

// ------------------------------------------------------------------ reading

/// Reads an .xlsx file.
pub fn read(bytes: &[u8]) -> Result<Workbook, String> {
    let zip = zip::ZipArchive::new(Cursor::new(bytes)).map_err(|e| format!("Not an .xlsx file: {e}"))?;
    let mut pkg = Pkg { zip };
    let wb = pkg.xml("xl/workbook.xml").ok_or("Not an .xlsx file")?;
    let rels: HashMap<String, String> = pkg
        .xml("xl/_rels/workbook.xml.rels")
        .map(|r| r.all("Relationship").iter().filter_map(|n| Some((n.attr("Id")?.to_string(), n.attr("Target")?.to_string()))).collect())
        .unwrap_or_default();
    let shared: Vec<String> = pkg
        .xml("xl/sharedStrings.xml")
        .map(|x| x.all("si").iter().map(|si| si.all("t").iter().map(|t| t.text.as_str()).collect::<String>()).collect())
        .unwrap_or_default();
    let xfs = read_styles(&mut pkg);
    let dxfs = read_dxfs(&mut pkg);
    let mut sheets: Vec<Sheet> = Vec::new();
    for s in wb.all("sheet") {
        let Some(target) = s.attr("r:id").and_then(|id| rels.get(id)) else { continue };
        let target = if let Some(t) = target.strip_prefix('/') { t.to_string() } else { format!("xl/{target}") };
        let mut sh = Sheet::named(s.attr("name").unwrap_or(&format!("Sheet{}", sheets.len() + 1)));
        if let Some(doc) = pkg.xml(&target) {
            // Shared formulas: the first cell holds the text (with si and ref), the others only si; their formula is the first one
            // moved by the distance between the cells.
            let mut masters: HashMap<String, (u32, u32, String)> = HashMap::new();
            for c in doc.all("c") {
                let Some((r, col)) = c.attr("r").and_then(parse_ref) else { continue };
                let t = c.attr("t");
                let v = c.child("v").map(|n| n.text.as_str()).unwrap_or("");
                let fnode = c.child("f");
                let mut f = fnode.map(|n| n.text.clone());
                if let Some(n) = fnode.filter(|n| n.attr("t") == Some("shared")) {
                    if let Some(si) = n.attr("si") {
                        if !n.text.trim().is_empty() {
                            masters.insert(si.to_string(), (r, col, n.text.clone()));
                        } else if let Some((mr, mc, text)) = masters.get(si) {
                            f = Some(crate::refs::offset(text, r as i64 - *mr as i64, col as i64 - *mc as i64));
                        }
                    }
                }
                let f = f.as_deref();
                let value = match t {
                    Some("s") => v.trim().parse::<usize>().ok().and_then(|i| shared.get(i)).cloned().unwrap_or_default(),
                    Some("inlineStr") => c.all("t").iter().map(|n| n.text.as_str()).collect(),
                    Some("b") => (if v == "1" { "TRUE" } else { "FALSE" }).to_string(),
                    _ => v.to_string(),
                };
                match f {
                    Some(f) if !f.trim().is_empty() => sh.set(r, col, &format!("={f}")),
                    _ => sh.set(r, col, &value),
                }
                if let Some(fmt) = c.attr("s").and_then(|i| i.parse::<usize>().ok()).and_then(|i| xfs.get(i)) {
                    sh.set_fmt(r, col, *fmt);
                }
            }
            // Column widths (<cols><col min max width>) and a frozen pane (<pane xSplit ySplit state="frozen">).
            for col in doc.all("col") {
                let (Some(a), Some(b)) = (col.attr("min").and_then(|v| v.parse::<u32>().ok()), col.attr("max").and_then(|v| v.parse::<u32>().ok())) else { continue };
                let Some(w) = col.attr("width").and_then(|v| v.parse::<f32>().ok()) else { continue };
                if a >= 1 && b >= a && b - a < 1024 {
                    for c in a..=b {
                        sh.set_col_width(c - 1, Some(w));
                    }
                }
            }
            if let Some(p) = doc.all("pane").first().filter(|p| matches!(p.attr("state"), Some("frozen" | "frozenSplit"))) {
                sh.freeze_rows = p.attr("ySplit").and_then(|v| v.parse::<f32>().ok()).unwrap_or(0.0) as u32;
                sh.freeze_cols = p.attr("xSplit").and_then(|v| v.parse::<f32>().ok()).unwrap_or(0.0) as u32;
            }
            // Merged cells (<mergeCells><mergeCell ref="B2:H2"/>).
            for m in doc.all("mergeCell") {
                if let Some((a, b)) = m.attr("ref").and_then(|r| r.split_once(':')).and_then(|(a, b)| Some((parse_ref(a)?, parse_ref(b)?))) {
                    let n = [a.0.min(b.0), a.1.min(b.1), a.0.max(b.0), a.1.max(b.1)];
                    if n[0] != n[2] || n[1] != n[3] {
                        sh.merges.push(n);
                    }
                }
            }
            // AutoFilter: its range and, per column, the values left shown.
            if let Some(af) = doc.all("autoFilter").first() {
                if let Some((a, b)) = af.attr("ref").and_then(|r| r.split_once(':')).and_then(|(a, b)| Some((parse_ref(a)?, parse_ref(b)?))) {
                    let mut f = crate::sheet::AutoFilter { row: a.0, c1: a.1.min(b.1), c2: a.1.max(b.1), cols: Vec::new() };
                    for fc in af.all("filterColumn") {
                        let Some(id) = fc.attr("colId").and_then(|v| v.parse::<u32>().ok()) else { continue };
                        let Some(filters) = fc.all("filters").first().copied() else { continue };
                        let mut vals: Vec<String> = filters.all("filter").iter().filter_map(|v| v.attr("val").map(str::to_string)).collect();
                        if filters.attr("blank") == Some("1") {
                            vals.push(String::new());
                        }
                        f.cols.push((f.c1 + id, vals));
                    }
                    sh.filter = Some(f);
                }
            }
            read_cond(&doc, &dxfs, &mut sh);
            read_validations(&doc, &mut sh);
            read_charts(&mut pkg, &target, &mut sh);
        }
        sheets.push(sh);
    }
    if sheets.is_empty() {
        sheets.push(Sheet::named("Sheet1"));
    }
    Ok(Workbook { sheets })
}

fn num_code(id: i32, code: Option<&str>) -> u8 {
    match id {
        2 => return 1,
        9 | 10 => return 2,
        3 => return 3,
        4 => return 4,
        14..=17 | 22 => return 5,
        _ => {}
    }
    if code.is_some_and(is_date_code) {
        return 5;
    }
    match code.map(str::trim) {
        Some(c) if c.contains('%') => 2,
        Some(c) if c.replace('"', "") == "0.00" => 1,
        Some("#,##0") => 3,
        Some("#,##0.00") => 4,
        _ => 0,
    }
}

/// A custom number format that shows a date: a y or d (or an m next to them) outside quoted text, escapes and [..] sections.
fn is_date_code(code: &str) -> bool {
    let mut plain = String::new();
    let (mut quoted, mut bracket, mut esc) = (false, false, false);
    for ch in code.chars() {
        if esc { esc = false; continue; }
        match ch {
            '\\' => esc = true,
            '"' => quoted = !quoted,
            '[' if !quoted => bracket = true,
            ']' if !quoted => bracket = false,
            _ if !quoted && !bracket => plain.push(ch.to_ascii_lowercase()),
            _ => {}
        }
    }
    plain.contains('y') || plain.contains('d')
}

/// The theme's colour scheme as ARGB, in the order cell styles index it: lt1, dk1, lt2, dk2, accent1..6, hlink, folHlink (the file
/// stores dk1 before lt1 and dk2 before lt2).
fn theme_colors(theme: &Node) -> Vec<u32> {
    let Some(scheme) = theme.all_local("clrScheme").first().copied() else { return Vec::new() };
    let mut v: Vec<u32> = scheme
        .children
        .iter()
        .map(|c| {
            c.children
                .iter()
                .find_map(|k| match k.name.rsplit(':').next() {
                    Some("srgbClr") => k.attr("val"),
                    Some("sysClr") => k.attr("lastClr"),
                    _ => None,
                })
                .and_then(|h| u32::from_str_radix(h, 16).ok())
                .map_or(0, |x| x | 0xFF00_0000)
        })
        .collect();
    if v.len() >= 4 {
        v.swap(0, 1);
        v.swap(2, 3);
    }
    v
}

/// An ARGB colour from a <fgColor>/<color> element: rgb, or a theme colour with an optional tint (-1 darker .. 1 lighter). 0 = none.
fn color_of(c: &Node, theme: &[u32]) -> u32 {
    let base = if let Some(rgb) = c.attr("rgb") {
        u32::from_str_radix(rgb, 16).map(|v| if rgb.len() == 6 { v | 0xFF00_0000 } else { v }).unwrap_or(0)
    } else if let Some(i) = c.attr("theme").and_then(|t| t.parse::<usize>().ok()) {
        theme.get(i).copied().unwrap_or(0)
    } else {
        0
    };
    match c.attr("tint").and_then(|t| t.parse::<f64>().ok()) {
        Some(t) if base != 0 && t != 0.0 => tinted(base, t),
        _ => base,
    }
}

/// Excel's tint: moves the HSL lightness toward black (t < 0) or white (t > 0).
fn tinted(argb: u32, t: f64) -> u32 {
    let ch = |s: u32| f64::from((argb >> s) & 0xFF) / 255.0;
    let (r, g, b) = (ch(16), ch(8), ch(0));
    let (max, min) = (r.max(g).max(b), r.min(g).min(b));
    let mut l = (max + min) / 2.0;
    let d = max - min;
    let s = if d == 0.0 { 0.0 } else { d / (1.0 - (2.0 * l - 1.0).abs()) };
    let h = if d == 0.0 {
        0.0
    } else if max == r {
        60.0 * (((g - b) / d).rem_euclid(6.0))
    } else if max == g {
        60.0 * ((b - r) / d + 2.0)
    } else {
        60.0 * ((r - g) / d + 4.0)
    };
    l = if t < 0.0 { l * (1.0 + t) } else { l * (1.0 - t) + t };
    let c = (1.0 - (2.0 * l - 1.0).abs()) * s;
    let x = c * (1.0 - ((h / 60.0).rem_euclid(2.0) - 1.0).abs());
    let m = l - c / 2.0;
    let (r1, g1, b1) = match (h / 60.0) as u32 {
        0 => (c, x, 0.0),
        1 => (x, c, 0.0),
        2 => (0.0, c, x),
        3 => (0.0, x, c),
        4 => (x, 0.0, c),
        _ => (c, 0.0, x),
    };
    let to = |v: f64| (((v + m) * 255.0).round().clamp(0.0, 255.0)) as u32;
    (argb & 0xFF00_0000) | (to(r1) << 16) | (to(g1) << 8) | to(b1)
}

/// Differential formats (<dxfs>), used by conditional formats: (fill, text colour, bold).
fn read_dxfs(pkg: &mut Pkg) -> Vec<(u32, u32, bool)> {
    let Some(root) = pkg.xml("xl/styles.xml") else { return Vec::new() };
    let theme = pkg.xml("xl/theme/theme1.xml").map(|t| theme_colors(&t)).unwrap_or_default();
    let Some(dx) = root.all("dxfs").first().copied() else { return Vec::new() };
    dx.kids("dxf")
        .map(|d| {
            // In a dxf the solid fill's colour is bgColor (Excel), though some writers use fgColor.
            let pf = d.child("fill").and_then(|f| f.child("patternFill"));
            let fill = pf.and_then(|p| p.child("bgColor").or(p.child("fgColor"))).map(|c| color_of(c, &theme)).unwrap_or(0);
            let font = d.child("font");
            let color = font.and_then(|f| f.child("color")).map(|c| color_of(c, &theme)).unwrap_or(0);
            let bold = font.and_then(|f| f.child("b")).is_some_and(|b| !matches!(b.attr("val"), Some("0") | Some("false")));
            (fill, color, bold)
        })
        .collect()
}

/// A rule operand from a cfRule formula: a number or a quoted string become the constant; other expressions are kept with a leading '='.
fn cond_operand(f: &str) -> String {
    let f = f.trim();
    if let Some(q) = f.strip_prefix('"').and_then(|q| q.strip_suffix('"')) {
        q.replace("\"\"", "\"")
    } else if f.parse::<f64>().is_ok() {
        f.to_string()
    } else {
        format!("={f}")
    }
}

/// The formula text for a rule operand (the reverse of `cond_operand`).
fn cond_formula(v: &str) -> String {
    if let Some(e) = v.strip_prefix('=') {
        e.to_string()
    } else if v.trim().parse::<f64>().is_ok() {
        v.trim().to_string()
    } else {
        format!("\"{}\"", v.replace('"', "\"\""))
    }
}

/// Conditional formats of a worksheet: cellIs, containsText, containsBlanks and notContainsBlanks rules, in priority order.
fn read_cond(doc: &Node, dxfs: &[(u32, u32, bool)], sh: &mut Sheet) {
    let mut found: Vec<(i64, crate::sheet::CondRule)> = Vec::new();
    for cf in doc.all("conditionalFormatting") {
        let Some(sq) = cf.attr("sqref") else { continue };
        for rule in cf.kids("cfRule") {
            let fs: Vec<String> = rule.kids("formula").map(|f| cond_operand(&f.text)).collect();
            let (op, v1, v2) = match rule.attr("type") {
                Some("cellIs") => {
                    let op = match rule.attr("operator") {
                        Some("greaterThan") => 0,
                        Some("lessThan") => 1,
                        Some("greaterThanOrEqual") => 2,
                        Some("lessThanOrEqual") => 3,
                        Some("equal") => 4,
                        Some("notEqual") => 5,
                        Some("between") => 6,
                        Some("notBetween") => 7,
                        _ => continue,
                    };
                    (op, fs.first().cloned().unwrap_or_default(), fs.get(1).cloned().unwrap_or_default())
                }
                Some("containsText") => (8, rule.attr("text").unwrap_or("").to_string(), String::new()),
                Some("containsBlanks") => (9, String::new(), String::new()),
                // LibreOffice saves the blank rules as formulas: LEN(TRIM(A10))=0 / >0.
                Some("expression") if fs.len() == 1 && fs[0].starts_with("=LEN(TRIM(") && fs[0].ends_with("))=0") => (9, String::new(), String::new()),
                Some("expression") if fs.len() == 1 && fs[0].starts_with("=LEN(TRIM(") && fs[0].ends_with("))>0") => (10, String::new(), String::new()),
                Some("notContainsBlanks") => (10, String::new(), String::new()),
                _ => continue,
            };
            let (fill, color, bold) = rule.attr("dxfId").and_then(|d| d.parse::<usize>().ok()).and_then(|d| dxfs.get(d).copied()).unwrap_or((0, 0, false));
            let prio = rule.attr("priority").and_then(|p| p.parse().ok()).unwrap_or(i64::MAX);
            for part in sq.split_whitespace() {
                let (a, b) = match part.split_once(':') {
                    Some((a, b)) => (parse_ref(a), parse_ref(b)),
                    None => (parse_ref(part), parse_ref(part)),
                };
                let (Some(a), Some(b)) = (a, b) else { continue };
                found.push((prio, crate::sheet::CondRule { r1: a.0.min(b.0), c1: a.1.min(b.1), r2: a.0.max(b.0), c2: a.1.max(b.1), op, v1: v1.clone(), v2: v2.clone(), fill, color, bold }));
            }
        }
    }
    found.sort_by_key(|f| f.0);
    sh.cond = found.into_iter().map(|f| f.1).collect();
}

/// Splits a list validation's quoted formula ("Yes,No,\"A, B\"") into its items.
fn list_items(f: &str) -> Vec<String> {
    f.split(',').map(|s| s.trim().to_string()).filter(|s| !s.is_empty()).collect()
}

/// Data validations of a worksheet (list, whole, decimal, textLength); other kinds (date, time, custom) are not kept.
fn read_validations(doc: &Node, sh: &mut Sheet) {
    for dv in doc.all("dataValidation") {
        let kind = match dv.attr("type") {
            Some("list") => 0,
            Some("whole") => 1,
            Some("decimal") => 2,
            Some("textLength") => 3,
            _ => continue,
        };
        let f1 = dv.child("formula1").map(|f| f.text.trim().to_string()).unwrap_or_default();
        let f2 = dv.child("formula2").map(|f| f.text.trim().to_string()).unwrap_or_default();
        let (mut v1, mut items) = (String::new(), Vec::new());
        if kind == 0 {
            match f1.strip_prefix('"').and_then(|q| q.strip_suffix('"')) {
                Some(q) => items = list_items(q),
                None => v1 = format!("={f1}"),
            }
        } else {
            v1 = cond_operand(&f1);
        }
        let op = match dv.attr("operator").unwrap_or("between") {
            "greaterThan" => 0,
            "lessThan" => 1,
            "greaterThanOrEqual" => 2,
            "lessThanOrEqual" => 3,
            "equal" => 4,
            "notEqual" => 5,
            "notBetween" => 7,
            _ => 6,
        };
        let base = crate::sheet::Validation {
            kind,
            op: if kind == 0 { 0 } else { op },
            v1,
            v2: if kind != 0 && op >= 6 { cond_operand(&f2) } else { String::new() },
            items,
            allow_blank: matches!(dv.attr("allowBlank"), Some("1") | Some("true")),
            error_title: dv.attr("errorTitle").unwrap_or("").to_string(),
            error: dv.attr("error").unwrap_or("").to_string(),
            ..Default::default()
        };
        for part in dv.attr("sqref").unwrap_or("").split_whitespace() {
            let (a, b) = match part.split_once(':') {
                Some((a, b)) => (parse_ref(a), parse_ref(b)),
                None => (parse_ref(part), parse_ref(part)),
            };
            let (Some(a), Some(b)) = (a, b) else { continue };
            sh.validations.push(crate::sheet::Validation { r1: a.0.min(b.0), c1: a.1.min(b.1), r2: a.0.max(b.0), c2: a.1.max(b.1), ..base.clone() });
        }
    }
}

/// cellXfs index -> appearance.
fn read_styles(pkg: &mut Pkg) -> Vec<CellFmt> {
    let Some(root) = pkg.xml("xl/styles.xml") else { return Vec::new() };
    let codes: HashMap<i32, String> =
        root.all("numFmt").iter().filter_map(|n| Some((n.attr("numFmtId")?.parse().ok()?, n.attr("formatCode")?.to_string()))).collect();
    let theme = pkg.xml("xl/theme/theme1.xml").map(|t| theme_colors(&t)).unwrap_or_default();
    // (bold, italic, underline, colour); a b/i/u element with val="0" or "false" turns it off.
    let on = |n: Option<&Node>| n.is_some_and(|e| !matches!(e.attr("val"), Some("0") | Some("false") | Some("none")));
    let fonts: Vec<(bool, bool, bool, u32)> = root
        .all("fonts")
        .first()
        .map(|f| f.kids("font").map(|n| (on(n.child("b")), on(n.child("i")), on(n.child("u")), n.child("color").map(|c| color_of(c, &theme)).unwrap_or(0))).collect())
        .unwrap_or_default();
    let fills: Vec<u32> = root
        .all("fills")
        .first()
        .map(|f| {
            f.kids("fill")
                .map(|n| {
                    let p = n.child("patternFill");
                    match (p.and_then(|p| p.attr("patternType")), p.and_then(|p| p.child("fgColor"))) {
                        (Some("solid"), Some(c)) => color_of(c, &theme),
                        _ => 0,
                    }
                })
                .collect()
        })
        .unwrap_or_default();
    let Some(xfs) = root.all("cellXfs").first().copied() else { return Vec::new() };
    xfs.kids("xf")
        .map(|xf| {
            let font = fonts.get(xf.attr("fontId").and_then(|v| v.parse().ok()).unwrap_or(0usize)).copied().unwrap_or((false, false, false, 0));
            // The default font's colour (usually theme text, i.e. black) is not a direct colour.
            let base = fonts.first().map(|f| f.3).unwrap_or(0);
            let id: i32 = xf.attr("numFmtId").and_then(|v| v.parse().ok()).unwrap_or(0);
            CellFmt {
                bold: font.0,
                italic: font.1,
                align: match xf.child("alignment").and_then(|a| a.attr("horizontal")) {
                    Some("left") => 1,
                    Some("center") => 2,
                    Some("right") => 3,
                    _ => 0,
                },
                num: num_code(id, codes.get(&id).map(String::as_str)),
                fill: fills.get(xf.attr("fillId").and_then(|v| v.parse().ok()).unwrap_or(0usize)).copied().unwrap_or(0),
                underline: font.2,
                color: if font.3 == base { 0 } else { font.3 },
            }
        })
        .collect()
}

fn resolve_path(dir: &str, target: &str) -> String {
    if let Some(t) = target.strip_prefix('/') {
        return t.to_string();
    }
    let mut parts: Vec<&str> = dir.split('/').filter(|p| !p.is_empty()).collect();
    for p in target.split('/') {
        match p {
            ".." => {
                parts.pop();
            }
            "." => {}
            p => parts.push(p),
        }
    }
    parts.join("/")
}

fn rels_of(pkg: &mut Pkg, part: &str) -> HashMap<String, String> {
    let (dir, file) = part.rsplit_once('/').unwrap_or(("", part));
    pkg.xml(&format!("{dir}/_rels/{file}.rels"))
        .map(|r| r.all("Relationship").iter().filter_map(|n| Some((n.attr("Id")?.to_string(), resolve_path(dir, n.attr("Target")?)))).collect())
        .unwrap_or_default()
}

/// "'Sheet 1'!$B$2:$B$6" -> (column, first row, last row), all 0-based.
fn range_of(f: &str) -> Option<(u32, u32, u32)> {
    let part = f.rsplit('!').next()?;
    let (a, b) = part.split_once(':').unwrap_or((part, part));
    let (r1, c1) = parse_ref(a)?;
    let (r2, _) = parse_ref(b)?;
    Some((c1, r1, r2))
}

/// Re-reads simple column / line / pie charts that point at cell ranges. Other chart kinds are skipped.
/// Element names are matched without their namespace prefix, because some writers (for example openpyxl) use a default namespace.
fn read_charts(pkg: &mut Pkg, sheet_path: &str, sh: &mut Sheet) {
    let Some(sheet_xml) = pkg.xml(sheet_path) else { return };
    let Some(draw_id) = sheet_xml.all_local("drawing").first().and_then(|d| d.attr_local("id")).map(str::to_string) else { return };
    let Some(draw_path) = rels_of(pkg, sheet_path).get(&draw_id).cloned() else { return };
    let Some(drawing) = pkg.xml(&draw_path) else { return };
    let drels = rels_of(pkg, &draw_path);
    for ch in drawing.all_local("chart") {
        let Some(path) = ch.attr_local("id").and_then(|id| drels.get(id)) else { continue };
        let Some(xml) = pkg.xml(path) else { continue };
        let bar = xml.all_local("barChart");
        let kind = if !xml.all_local("pieChart").is_empty() {
            2
        } else if !xml.all_local("doughnutChart").is_empty() {
            5
        } else if !xml.all_local("lineChart").is_empty() {
            1
        } else if !xml.all_local("areaChart").is_empty() {
            4
        } else if let Some(b) = bar.first() {
            if b.all_local("barDir").first().and_then(|d| d.attr_local("val")) == Some("bar") { 3 } else { 0 }
        } else {
            continue;
        };
        let sers = xml.all_local("ser");
        let f_of = |s: &Node, tag: &str| s.all_local(tag).first().and_then(|n| n.all_local("f").first().map(|f| f.text.clone()));
        let vals: Vec<(u32, u32, u32)> = sers.iter().filter_map(|s| f_of(s, "val").and_then(|f| range_of(&f))).collect();
        let Some(first) = vals.first().copied() else { continue };
        let cat = sers.first().and_then(|s| f_of(s, "cat")).and_then(|f| range_of(&f));
        let header = sers.first().and_then(|s| s.all_local("tx").first().map(|t| !t.all_local("f").is_empty())).unwrap_or(false);
        sh.charts.push(ChartSpec {
            kind,
            r1: if header { first.1.saturating_sub(1) } else { first.1 },
            c1: cat.map(|c| c.0).unwrap_or(first.0),
            r2: first.2,
            c2: vals.last().map(|v| v.0).unwrap_or(first.0),
            header,
            title: xml.all_local("title").first().and_then(|t| t.all_local("t").first().map(|t| t.text.clone())).unwrap_or_default(),
        });
    }
}

// ------------------------------------------------------------------ writing

const HDR: &str = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
const NS_MAIN: &str = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
const NS_R: &str = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
const NS_PKG_REL: &str = "http://schemas.openxmlformats.org/package/2006/relationships";

/// The font of a cell format: bold, italic, underline and colour.
fn font_key(f: &CellFmt) -> (bool, bool, bool, u32) {
    (f.bold, f.italic, f.underline, f.color)
}

fn styles_xml(xfs: &[CellFmt], fills: &[u32], dxfs: &[(u32, u32, bool)]) -> String {
    let mut fonts: Vec<(bool, bool, bool, u32)> = vec![(false, false, false, 0)];
    for f in xfs {
        if !fonts.contains(&font_key(f)) {
            fonts.push(font_key(f));
        }
    }
    let mut s = format!("<styleSheet xmlns=\"{NS_MAIN}\"><fonts count=\"{}\">", fonts.len());
    for (b, i, u, c) in &fonts {
        s += &format!(
            "<font>{}{}{}<sz val=\"11\"/>{}<name val=\"Calibri\"/></font>",
            if *b { "<b/>" } else { "" },
            if *i { "<i/>" } else { "" },
            if *u { "<u/>" } else { "" },
            if *c != 0 { format!("<color rgb=\"{c:08X}\"/>") } else { String::new() }
        );
    }
    s += &format!("</fonts><fills count=\"{}\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>", 2 + fills.len());
    for c in fills {
        s += &format!("<fill><patternFill patternType=\"solid\"><fgColor rgb=\"{c:08X}\"/><bgColor indexed=\"64\"/></patternFill></fill>");
    }
    s += "</fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>";
    s += &format!("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"{}\">", xfs.len());
    for f in xfs {
        let num_id = [0, 2, 9, 3, 4, 14][(f.num as usize).min(5)];
        let font_id = fonts.iter().position(|k| *k == font_key(f)).unwrap_or(0);
        let fill_id = if f.fill == 0 { 0 } else { 2 + fills.iter().position(|&c| c == f.fill).unwrap_or(0) };
        s += &format!("<xf numFmtId=\"{num_id}\" fontId=\"{font_id}\" fillId=\"{fill_id}\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\"");
        if f.align != 0 {
            s += &format!(" applyAlignment=\"1\"><alignment horizontal=\"{}\"/></xf>", ["general", "left", "center", "right"][(f.align as usize).min(3)]);
        } else {
            s += "/>";
        }
    }
    s += "</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>";
    if !dxfs.is_empty() {
        s += &format!("<dxfs count=\"{}\">", dxfs.len());
        for (fill, color, bold) in dxfs {
            s += "<dxf>";
            if *bold || *color != 0 {
                s += &format!("<font>{}{}</font>", if *bold { "<b/>" } else { "" }, if *color != 0 { format!("<color rgb=\"{color:08X}\"/>") } else { String::new() });
            }
            if *fill != 0 {
                s += &format!("<fill><patternFill patternType=\"solid\"><bgColor rgb=\"{fill:08X}\"/></patternFill></fill>");
            }
            s += "</dxf>";
        }
        s += "</dxfs>";
    }
    s + "</styleSheet>"
}

fn quote_sheet(name: &str) -> String {
    format!("'{}'", name.replace('\'', "''"))
}

fn abs_ref(r: u32, c: u32) -> String {
    format!("${}${}", col_name(c), r + 1)
}

fn range_ref(sheet: &str, c: u32, r1: u32, r2: u32) -> String {
    format!("{}!{}:{}", quote_sheet(sheet), abs_ref(r1, c), abs_ref(r2, c))
}

/// DrawingML chart part: formulas refer to the cells, so Excel and LibreOffice draw it from the sheet data.
pub fn chart_xml(sheet_name: &str, spec: &ChartSpec) -> String {
    let first = spec.r1 + u32::from(spec.header);
    let multi = spec.c2 > spec.c1;
    let ser_cols: Vec<u32> = if multi { (spec.c1 + 1..=spec.c2).collect() } else { vec![spec.c1] };
    let mut ser = String::new();
    for (k, &c) in ser_cols.iter().enumerate() {
        ser += &format!("<c:ser><c:idx val=\"{k}\"/><c:order val=\"{k}\"/>");
        if spec.header {
            ser += &format!("<c:tx><c:strRef><c:f>{}</c:f></c:strRef></c:tx>", esc(&format!("{}!{}", quote_sheet(sheet_name), abs_ref(spec.r1, c))));
        } else {
            ser += &format!("<c:tx><c:v>Series {}</c:v></c:tx>", k + 1);
        }
        if multi {
            ser += &format!("<c:cat><c:strRef><c:f>{}</c:f></c:strRef></c:cat>", esc(&range_ref(sheet_name, spec.c1, first, spec.r2)));
        }
        ser += &format!("<c:val><c:numRef><c:f>{}</c:f></c:numRef></c:val></c:ser>", esc(&range_ref(sheet_name, c, first, spec.r2)));
        if spec.kind == 2 || spec.kind == 5 {
            break; // a pie or doughnut shows one series
        }
    }
    let axes = "<c:axId val=\"111\"/><c:axId val=\"222\"/>";
    let plot = match spec.kind {
        1 => format!("<c:lineChart><c:grouping val=\"standard\"/><c:varyColors val=\"0\"/>{ser}<c:marker val=\"1\"/>{axes}</c:lineChart>"),
        2 => format!("<c:pieChart><c:varyColors val=\"1\"/>{ser}<c:firstSliceAng val=\"0\"/></c:pieChart>"),
        3 => format!("<c:barChart><c:barDir val=\"bar\"/><c:grouping val=\"clustered\"/><c:varyColors val=\"0\"/>{ser}{axes}</c:barChart>"),
        4 => format!("<c:areaChart><c:grouping val=\"standard\"/><c:varyColors val=\"0\"/>{ser}{axes}</c:areaChart>"),
        5 => format!("<c:doughnutChart><c:varyColors val=\"1\"/>{ser}<c:firstSliceAng val=\"0\"/><c:holeSize val=\"50\"/></c:doughnutChart>"),
        _ => format!("<c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/><c:varyColors val=\"0\"/>{ser}{axes}</c:barChart>"),
    };
    let ax = if spec.kind == 2 || spec.kind == 5 {
        String::new()
    } else {
        // A horizontal bar chart has its categories on the left and its values along the bottom.
        let (cat_pos, val_pos) = if spec.kind == 3 { ("l", "b") } else { ("b", "l") };
        format!("<c:catAx><c:axId val=\"111\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/><c:axPos val=\"{cat_pos}\"/><c:crossAx val=\"222\"/></c:catAx><c:valAx><c:axId val=\"222\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/><c:axPos val=\"{val_pos}\"/><c:crossAx val=\"111\"/></c:valAx>")
    };
    let title = if spec.title.is_empty() {
        "<c:autoTitleDeleted val=\"1\"/>".to_string()
    } else {
        format!("<c:title><c:tx><c:rich><a:bodyPr/><a:p><a:r><a:t>{}</a:t></a:r></a:p></c:rich></c:tx><c:overlay val=\"0\"/></c:title><c:autoTitleDeleted val=\"0\"/>", esc(&spec.title))
    };
    format!("{HDR}<c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"{NS_R}\"><c:chart>{title}<c:plotArea><c:layout/>{plot}{ax}</c:plotArea><c:legend><c:legendPos val=\"b\"/></c:legend><c:plotVisOnly val=\"1\"/></c:chart></c:chartSpace>")
}

fn drawing_xml(count: usize, first_row: u32, col: u32) -> String {
    let mut s = format!("{HDR}<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" xmlns:r=\"{NS_R}\">");
    for k in 0..count as u32 {
        let r0 = first_row + k * 17;
        s += &format!("<xdr:twoCellAnchor><xdr:from><xdr:col>{col}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>{r0}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from><xdr:to><xdr:col>{}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>{}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>", col + 8, r0 + 16);
        s += &format!("<xdr:graphicFrame macro=\"\"><xdr:nvGraphicFramePr><xdr:cNvPr id=\"{}\" name=\"Chart {}\"/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr><xdr:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/></xdr:xfrm>", k + 2, k + 1);
        s += &format!("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/chart\"><c:chart r:id=\"rId{}\"/></a:graphicData></a:graphic></xdr:graphicFrame><xdr:clientData/></xdr:twoCellAnchor>", k + 1);
    }
    s + "</xdr:wsDr>"
}

fn worksheet_xml(s: &Sheet, book: &[Sheet], xfs: &[CellFmt], max_r: u32, max_c: u32, dxf_base: usize) -> String {
    let mut sb = format!("{HDR}<worksheet xmlns=\"{NS_MAIN}\" xmlns:r=\"{NS_R}\">");
    if s.freeze_rows > 0 || s.freeze_cols > 0 {
        let (fr, fc) = (s.freeze_rows, s.freeze_cols);
        let pane = if fr > 0 && fc > 0 { "bottomRight" } else if fr > 0 { "bottomLeft" } else { "topRight" };
        sb += &format!("<sheetViews><sheetView workbookViewId=\"0\"><pane{}{} topLeftCell=\"{}\" activePane=\"{pane}\" state=\"frozen\"/></sheetView></sheetViews>",
            if fc > 0 { format!(" xSplit=\"{fc}\"") } else { String::new() }, if fr > 0 { format!(" ySplit=\"{fr}\"") } else { String::new() }, ref_name(fr, fc));
    }
    let widths = s.col_width_entries();
    if !widths.is_empty() {
        sb += "<cols>";
        for (c, w) in widths {
            sb += &format!("<col min=\"{}\" max=\"{}\" width=\"{w}\" customWidth=\"1\"/>", c + 1, c + 1);
        }
        sb += "</cols>";
    }
    sb += "<sheetData>";
    let fmt_keys: std::collections::HashSet<(u32, u32)> = s.fmt_entries().iter().map(|e| (e.0, e.1)).collect();
    for (&r, used) in s.used_cells().range(0..max_r) {
        let cs: Vec<u32> = used.iter().copied().filter(|&c| c < max_c && (!s.raw(r, c).is_empty() || fmt_keys.contains(&(r, c)))).collect();
        if cs.is_empty() {
            continue;
        }
        sb += &format!("<row r=\"{}\"{}>", r + 1, if s.row_visible(r) { "" } else { " hidden=\"1\"" });
        for c in cs {
            let t = s.raw(r, c);
            let reference = ref_name(r, c);
            let xi = xfs.iter().position(|f| *f == s.fmt_of(r, c)).unwrap_or(0);
            let sa = if xi > 0 { format!(" s=\"{xi}\"") } else { String::new() };
            if t.is_empty() {
                sb += &format!("<c r=\"{reference}\"{sa}/>");
            } else if let Some(f) = t.strip_prefix('=') {
                let f = esc(f);
                match s.value_in(r, c, book) {
                    Value::Number(n) if n.is_finite() => sb += &format!("<c r=\"{reference}\"{sa}><f>{f}</f><v>{n}</v></c>"),
                    Value::Number(_) => sb += &format!("<c r=\"{reference}\"{sa} t=\"e\"><f>{f}</f><v>#NUM!</v></c>"),
                    Value::Bool(b) => sb += &format!("<c r=\"{reference}\"{sa} t=\"b\"><f>{f}</f><v>{}</v></c>", u8::from(b)),
                    Value::Error(e) => sb += &format!("<c r=\"{reference}\"{sa} t=\"e\"><f>{f}</f><v>{}</v></c>", esc(&e)),
                    Value::Text(v) => sb += &format!("<c r=\"{reference}\"{sa} t=\"str\"><f>{f}</f><v>{}</v></c>", esc(&v)),
                }
            } else if parse_number(&t).is_some_and(|n| n.is_finite()) {
                sb += &format!("<c r=\"{reference}\"{sa}><v>{}</v></c>", t.trim());
            } else {
                sb += &format!("<c r=\"{reference}\"{sa} t=\"inlineStr\"><is><t xml:space=\"preserve\">{}</t></is></c>", esc(&t));
            }
        }
        sb += "</row>";
    }
    sb += "</sheetData>";
    if let Some(f) = &s.filter {
        // The filter covers the header row down to the last used row; hidden rows are marked above, as Excel does.
        let last = s.rows().max(f.row + 1) - 1;
        sb += &format!("<autoFilter ref=\"{}:{}\">", ref_name(f.row, f.c1), ref_name(last, f.c2));
        for (c, vals) in &f.cols {
            let blank = vals.iter().any(|v| v.is_empty());
            sb += &format!("<filterColumn colId=\"{}\"><filters{}>", c.saturating_sub(f.c1), if blank { " blank=\"1\"" } else { "" });
            for v in vals.iter().filter(|v| !v.is_empty()) {
                sb += &format!("<filter val=\"{}\"/>", esc(v));
            }
            sb += "</filters></filterColumn>";
        }
        sb += "</autoFilter>";
    }
    if !s.merges.is_empty() {
        // Schema order: sheetData, autoFilter, mergeCells, ..., drawing.
        sb += &format!("<mergeCells count=\"{}\">", s.merges.len());
        for m in &s.merges {
            sb += &format!("<mergeCell ref=\"{}:{}\"/>", ref_name(m[0], m[1]), ref_name(m[2], m[3]));
        }
        sb += "</mergeCells>";
    }
    // Schema order: mergeCells, phoneticPr, conditionalFormatting, ...; one element per rule, priority = list order.
    for (i, cr) in s.cond.iter().enumerate() {
        let range = if cr.r1 == cr.r2 && cr.c1 == cr.c2 { ref_name(cr.r1, cr.c1) } else { format!("{}:{}", ref_name(cr.r1, cr.c1), ref_name(cr.r2, cr.c2)) };
        let tl = ref_name(cr.r1, cr.c1);
        let head = format!("<conditionalFormatting sqref=\"{range}\"><cfRule dxfId=\"{}\" priority=\"{}\"", dxf_base + i, i + 1);
        let ops = ["greaterThan", "lessThan", "greaterThanOrEqual", "lessThanOrEqual", "equal", "notEqual", "between", "notBetween"];
        sb += &head;
        sb += &match cr.op {
            0..=7 => {
                let mut x = format!(" type=\"cellIs\" operator=\"{}\"><formula>{}</formula>", ops[cr.op as usize], esc(&cond_formula(&cr.v1)));
                if cr.op >= 6 {
                    x += &format!("<formula>{}</formula>", esc(&cond_formula(&cr.v2)));
                }
                x
            }
            8 => format!(" type=\"containsText\" operator=\"containsText\" text=\"{}\"><formula>NOT(ISERROR(SEARCH({},{tl})))</formula>", esc(&cr.v1), esc(&format!("\"{}\"", cr.v1.replace('"', "\"\"")))),
            9 => format!(" type=\"containsBlanks\"><formula>LEN(TRIM({tl}))=0</formula>"),
            _ => format!(" type=\"notContainsBlanks\"><formula>LEN(TRIM({tl}))&gt;0</formula>"),
        };
        sb += "</cfRule></conditionalFormatting>";
    }
    // Schema order: conditionalFormatting, dataValidations, hyperlinks, ..., drawing.
    if !s.validations.is_empty() {
        sb += &format!("<dataValidations count=\"{}\">", s.validations.len());
        let ops = ["greaterThan", "lessThan", "greaterThanOrEqual", "lessThanOrEqual", "equal", "notEqual", "between", "notBetween"];
        for v in &s.validations {
            let range = if v.r1 == v.r2 && v.c1 == v.c2 { ref_name(v.r1, v.c1) } else { format!("{}:{}", ref_name(v.r1, v.c1), ref_name(v.r2, v.c2)) };
            let ty = ["list", "whole", "decimal", "textLength"][(v.kind as usize).min(3)];
            sb += &format!("<dataValidation type=\"{ty}\"");
            if v.kind != 0 {
                sb += &format!(" operator=\"{}\"", ops[(v.op as usize).min(7)]);
            }
            sb += &format!(" allowBlank=\"{}\" showErrorMessage=\"1\"", if v.allow_blank { 1 } else { 0 });
            if !v.error_title.is_empty() {
                sb += &format!(" errorTitle=\"{}\"", esc(&v.error_title));
            }
            if !v.error.is_empty() {
                sb += &format!(" error=\"{}\"", esc(&v.error));
            }
            sb += &format!(" sqref=\"{range}\">");
            if v.kind == 0 {
                let f = if let Some(r) = v.v1.strip_prefix('=') { r.to_string() } else { format!("\"{}\"", v.items.join(",")) };
                sb += &format!("<formula1>{}</formula1>", esc(&f));
            } else {
                sb += &format!("<formula1>{}</formula1>", esc(&cond_formula(&v.v1)));
                if v.op >= 6 {
                    sb += &format!("<formula2>{}</formula2>", esc(&cond_formula(&v.v2)));
                }
            }
            sb += "</dataValidation>";
        }
        sb += "</dataValidations>";
    }
    if !s.charts.is_empty() {
        sb += "<drawing r:id=\"rId1\"/>";
    }
    sb + "</worksheet>"
}

fn sheet_title(name: &str) -> String {
    name.chars().take(31).collect()
}

/// Writes an .xlsx file.
pub fn write(wb: &Workbook) -> Result<Vec<u8>, String> {
    let mut z = zip::ZipWriter::new(Cursor::new(Vec::new()));
    let opts = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Deflated);
    let mut put = |name: &str, body: &str| -> Result<(), String> {
        z.start_file(name, opts).map_err(|e| e.to_string())?;
        z.write_all(body.as_bytes()).map_err(|e| e.to_string())
    };
    let n = wb.sheets.len();
    let mut xfs = vec![CellFmt::default()];
    for s in &wb.sheets {
        for (_, _, f) in s.fmt_entries() {
            if !xfs.contains(&f) {
                xfs.push(f);
            }
        }
    }
    let mut fills: Vec<u32> = Vec::new();
    for f in &xfs {
        if f.fill != 0 && !fills.contains(&f.fill) {
            fills.push(f.fill);
        }
    }
    let mut chart_no: HashMap<(usize, usize), usize> = HashMap::new();
    let mut cn = 0;
    for (si, s) in wb.sheets.iter().enumerate() {
        for k in 0..s.charts.len() {
            cn += 1;
            chart_no.insert((si, k), cn);
        }
    }
    let ct = |part: &str, ty: &str| format!("<Override PartName=\"{part}\" ContentType=\"{ty}\"/>");
    let mut types = format!("{HDR}<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>");
    types += &ct("/xl/workbook.xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml");
    for i in 1..=n {
        types += &ct(&format!("/xl/worksheets/sheet{i}.xml"), "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml");
    }
    types += &ct("/xl/styles.xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml");
    for (si, s) in wb.sheets.iter().enumerate() {
        if !s.charts.is_empty() {
            types += &ct(&format!("/xl/drawings/drawing{}.xml", si + 1), "application/vnd.openxmlformats-officedocument.drawing+xml");
        }
    }
    for i in 1..=cn {
        types += &ct(&format!("/xl/charts/chart{i}.xml"), "application/vnd.openxmlformats-officedocument.drawingml.chart+xml");
    }
    types += "</Types>";
    put("[Content_Types].xml", &types)?;
    put("_rels/.rels", &format!("{HDR}<Relationships xmlns=\"{NS_PKG_REL}\"><Relationship Id=\"rId1\" Type=\"{NS_R}/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"))?;
    let mut book = format!("{HDR}<workbook xmlns=\"{NS_MAIN}\" xmlns:r=\"{NS_R}\"><sheets>");
    for (i, s) in wb.sheets.iter().enumerate() {
        book += &format!("<sheet name=\"{}\" sheetId=\"{}\" r:id=\"rId{}\"/>", esc(&sheet_title(&s.name)), i + 1, i + 1);
    }
    // Each AutoFilter also needs the hidden _FilterDatabase name of its range (Excel and LibreOffice look the filter up by it).
    let mut names = String::new();
    for (i, s) in wb.sheets.iter().enumerate() {
        if let Some(f) = &s.filter {
            let last = s.rows().max(f.row + 1) - 1;
            names += &format!("<definedName name=\"_xlnm._FilterDatabase\" localSheetId=\"{i}\" hidden=\"1\">{}!${}${}:${}${}</definedName>",
                esc(&quote_sheet(&sheet_title(&s.name))), col_name(f.c1), f.row + 1, col_name(f.c2), last + 1);
        }
    }
    let names = if names.is_empty() { names } else { format!("<definedNames>{names}</definedNames>") };
    put("xl/workbook.xml", &(book + "</sheets>" + &names + "<calcPr fullCalcOnLoad=\"1\"/></workbook>"))?;
    let mut brels = format!("{HDR}<Relationships xmlns=\"{NS_PKG_REL}\">");
    for i in 1..=n {
        brels += &format!("<Relationship Id=\"rId{i}\" Type=\"{NS_R}/worksheet\" Target=\"worksheets/sheet{i}.xml\"/>");
    }
    put("xl/_rels/workbook.xml.rels", &(brels + &format!("<Relationship Id=\"rIdStyles\" Type=\"{NS_R}/styles\" Target=\"styles.xml\"/></Relationships>")))?;
    let dxfs: Vec<(u32, u32, bool)> = wb.sheets.iter().flat_map(|s| s.cond.iter().map(|c| (c.fill, c.color, c.bold))).collect();
    put("xl/styles.xml", &format!("{HDR}{}", styles_xml(&xfs, &fills, &dxfs)))?;
    let mut dxf_base = 0;
    for (si, s) in wb.sheets.iter().enumerate() {
        let max_r = s.rows().max(s.fmt_entries().iter().map(|e| e.0 + 1).max().unwrap_or(0));
        let max_c = s.cols().max(s.fmt_entries().iter().map(|e| e.1 + 1).max().unwrap_or(0));
        put(&format!("xl/worksheets/sheet{}.xml", si + 1), &worksheet_xml(s, &wb.sheets, &xfs, max_r, max_c, dxf_base))?;
        dxf_base += s.cond.len();
        if !s.charts.is_empty() {
            put(&format!("xl/worksheets/_rels/sheet{}.xml.rels", si + 1), &format!("{HDR}<Relationships xmlns=\"{NS_PKG_REL}\"><Relationship Id=\"rId1\" Type=\"{NS_R}/drawing\" Target=\"../drawings/drawing{}.xml\"/></Relationships>", si + 1))?;
            put(&format!("xl/drawings/drawing{}.xml", si + 1), &drawing_xml(s.charts.len(), 1, max_c + 1))?;
            let mut drels = format!("{HDR}<Relationships xmlns=\"{NS_PKG_REL}\">");
            for k in 0..s.charts.len() {
                drels += &format!("<Relationship Id=\"rId{}\" Type=\"{NS_R}/chart\" Target=\"../charts/chart{}.xml\"/>", k + 1, chart_no[&(si, k)]);
            }
            put(&format!("xl/drawings/_rels/drawing{}.xml.rels", si + 1), &(drels + "</Relationships>"))?;
            for (k, spec) in s.charts.iter().enumerate() {
                put(&format!("xl/charts/chart{}.xml", chart_no[&(si, k)]), &chart_xml(&sheet_title(&s.name), spec))?;
            }
        }
    }
    let cur = z.finish().map_err(|e| e.to_string())?;
    Ok(cur.into_inner())
}

#[cfg(test)]
mod theme_tests {
    use super::*;

    #[test]
    fn theme_fills_resolve_with_tints() {
        let theme = xml::parse(
            br#"<a:theme xmlns:a="x"><a:themeElements><a:clrScheme name="t"><a:dk1><a:sysClr val="windowText" lastClr="000000"/></a:dk1><a:lt1><a:sysClr val="window" lastClr="FFFFFF"/></a:lt1><a:dk2><a:srgbClr val="1F497D"/></a:dk2><a:lt2><a:srgbClr val="EEECE1"/></a:lt2><a:accent1><a:srgbClr val="4F81BD"/></a:accent1><a:accent2><a:srgbClr val="0B4A64"/></a:accent2></a:clrScheme></a:themeElements></a:theme>"#,
        )
        .unwrap();
        let t = theme_colors(&theme);
        assert_eq!(&t[..6], &[0xFFFF_FFFF, 0xFF00_0000, 0xFFEE_ECE1, 0xFF1F_497D, 0xFF4F_81BD, 0xFF0B_4A64]);
        let c = |x: &str| color_of(&xml::parse(x.as_bytes()).unwrap(), &t);
        assert_eq!(c(r#"<fgColor theme="5"/>"#), 0xFF0B_4A64);
        assert_eq!(c(r#"<fgColor rgb="FFF3F3F3"/>"#), 0xFFF3_F3F3);
        assert_eq!(c(r#"<fgColor theme="1" tint="0.5"/>"#), 0xFF80_8080);
        assert_eq!(c(r#"<fgColor theme="0" tint="-0.25"/>"#), 0xFFBF_BFBF);
        assert_eq!(c(r#"<fgColor indexed="64"/>"#), 0);
    }
}
