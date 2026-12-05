//! PDF edits that keep the file's content as it is: crop boxes, document properties, bookmarks and comment annotations
//! (sticky notes that other PDF readers list, reply to and edit, rather than marks burned into the page).

use crate::pdf::{deref, flat_page, load, number, rotation_of, save, text_string};
use lopdf::{dictionary, Dictionary, Document, Object, ObjectId};

fn err<E: std::fmt::Display>(e: E) -> String {
    e.to_string()
}

/// A PDF text string: PDFDocEncoding when plain ASCII, else UTF-16BE with a byte order mark.
pub(crate) fn pdf_text(s: &str) -> Object {
    if s.chars().all(|c| (' '..='~').contains(&c) || c == '\n' || c == '\t') {
        Object::string_literal(s.as_bytes().to_vec())
    } else {
        let mut b = vec![0xFE, 0xFF];
        for u in s.encode_utf16() {
            b.extend(u.to_be_bytes());
        }
        Object::String(b, lopdf::StringFormat::Hexadecimal)
    }
}

/// A PDF date for now: D:YYYYMMDDHHmmSSZ (UTC).
fn pdf_date() -> String {
    let secs = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0);
    let days = secs.div_euclid(86_400);
    let rem = secs.rem_euclid(86_400);
    // Civil date from days since 1970-01-01 (Howard Hinnant's algorithm).
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = yoe + era * 400 + if m <= 2 { 1 } else { 0 };
    format!("D:{y:04}{m:02}{d:02}{:02}{:02}{:02}Z", rem / 3600, rem % 3600 / 60, rem % 60)
}

/// Maps a point given on the page as displayed (0..1, origin top left) to the unrotated page (0..1, origin bottom left).
fn displayed_to_page(x: f32, y: f32, rot: i64) -> (f32, f32) {
    match rot.rem_euclid(360) {
        90 => (y, x),
        180 => (1.0 - x, y),
        270 => (1.0 - y, 1.0 - x),
        _ => (x, 1.0 - y),
    }
}

/// The box the page shows (its crop box, else its media box) as (x0, y0, x1, y1).
fn visible_box(doc: &Document, page: &Dictionary) -> (f32, f32, f32, f32) {
    for key in [&b"CropBox"[..], b"MediaBox"] {
        if let Ok(Object::Array(a)) = page.get(key).map(|o| deref(doc, o)) {
            let v: Vec<f32> = a.iter().filter_map(|o| number(deref(doc, o))).collect();
            if v.len() == 4 {
                return (v[0].min(v[2]), v[1].min(v[3]), v[0].max(v[2]), v[1].max(v[3]));
            }
        }
    }
    (0.0, 0.0, 595.0, 842.0)
}

/// Crops pages: `left`, `top`, `right` and `bottom` are the share (0..1) of the page as displayed to cut from each edge. `pages` are
/// zero-based; empty means every page. The content stays in the file (as in Acrobat), only the visible box shrinks.
pub fn crop(bytes: &[u8], pages: &[usize], left: f32, top: f32, right: f32, bottom: f32) -> Result<Vec<u8>, String> {
    if left < 0.0 || top < 0.0 || right < 0.0 || bottom < 0.0 || left + right >= 0.95 || top + bottom >= 0.95 {
        return Err("Crop margins leave too little of the page".into());
    }
    let mut doc = load(bytes)?;
    let ids: Vec<ObjectId> = doc.get_pages().values().copied().collect();
    if let Some(p) = pages.iter().find(|p| **p >= ids.len()) {
        return Err(format!("Page {} is not in this document ({} pages)", p + 1, ids.len()));
    }
    for (i, id) in ids.iter().enumerate() {
        if !pages.is_empty() && !pages.contains(&i) {
            continue;
        }
        let page = flat_page(&doc, *id)?;
        let rot = rotation_of(&doc, &page);
        let (x0, y0, x1, y1) = visible_box(&doc, &page);
        let a = displayed_to_page(left, top, rot);
        let b = displayed_to_page(1.0 - right, 1.0 - bottom, rot);
        let (u0, u1) = (a.0.min(b.0), a.0.max(b.0));
        let (v0, v1) = (a.1.min(b.1), a.1.max(b.1));
        let w = x1 - x0;
        let h = y1 - y0;
        let bx = vec![Object::Real(x0 + u0 * w), Object::Real(y0 + v0 * h), Object::Real(x0 + u1 * w), Object::Real(y0 + v1 * h)];
        if let Ok(Object::Dictionary(d)) = doc.get_object_mut(*id) {
            d.set("CropBox", Object::Array(bx));
        }
    }
    save(doc)
}

const INFO_KEYS: [&str; 7] = ["Title", "Author", "Subject", "Keywords", "Creator", "Producer", "CreationDate"];

/// The document properties (Title, Author, Subject, Keywords, Creator, Producer, CreationDate) that are set, in that order.
pub fn metadata(bytes: &[u8]) -> Result<Vec<(String, String)>, String> {
    let doc = load(bytes)?;
    let info = match doc.trailer.get(b"Info").map(|o| deref(&doc, o)) {
        Ok(Object::Dictionary(d)) => d.clone(),
        _ => return Ok(Vec::new()),
    };
    Ok(INFO_KEYS
        .iter()
        .filter_map(|k| match info.get(k.as_bytes()).map(|o| deref(&doc, o)) {
            Ok(Object::String(s, _)) => Some((k.to_string(), text_string(s))),
            _ => None,
        })
        .filter(|(_, v)| !v.trim().is_empty())
        .collect())
}

/// Sets Title, Author, Subject and Keywords ("" removes one) and the modification date. The XMP metadata stream, which would still
/// carry the old values for readers that prefer it, is dropped.
pub fn set_metadata(bytes: &[u8], title: &str, author: &str, subject: &str, keywords: &str) -> Result<Vec<u8>, String> {
    let mut doc = load(bytes)?;
    let mut info = match doc.trailer.get(b"Info").map(|o| deref(&doc, o)) {
        Ok(Object::Dictionary(d)) => d.clone(),
        _ => Dictionary::new(),
    };
    for (k, v) in [("Title", title), ("Author", author), ("Subject", subject), ("Keywords", keywords)] {
        if v.trim().is_empty() {
            info.remove(k.as_bytes());
        } else {
            info.set(k, pdf_text(v.trim()));
        }
    }
    info.set("ModDate", Object::string_literal(pdf_date()));
    let id = doc.add_object(Object::Dictionary(info));
    doc.trailer.set("Info", Object::Reference(id));
    if let Ok(root) = doc.trailer.get(b"Root").and_then(|o| o.as_reference()) {
        if let Ok(Object::Dictionary(cat)) = doc.get_object_mut(root) {
            cat.remove(b"Metadata");
        }
    }
    save(doc)
}

/// One bookmark to write: its title, zero-based target page and nesting level (0 top).
pub struct Bookmark {
    pub title: String,
    pub page: usize,
    pub level: u32,
}

/// Replaces the bookmarks with `marks` (in reading order; a level may go at most one deeper than the one before). Empty removes them.
pub fn set_outline(bytes: &[u8], marks: &[Bookmark]) -> Result<Vec<u8>, String> {
    let mut doc = load(bytes)?;
    let pages: Vec<ObjectId> = doc.get_pages().values().copied().collect();
    let root = doc.trailer.get(b"Root").and_then(|o| o.as_reference()).map_err(err)?;
    if marks.is_empty() {
        if let Ok(Object::Dictionary(cat)) = doc.get_object_mut(root) {
            cat.remove(b"Outlines");
            if cat.get(b"PageMode").ok().and_then(|o| o.as_name().ok()) == Some(b"UseOutlines") {
                cat.remove(b"PageMode");
            }
        }
        return save(doc);
    }
    let outlines = doc.new_object_id();
    let ids: Vec<ObjectId> = marks.iter().map(|_| doc.new_object_id()).collect();
    // Parent of each item: the closest earlier item one level up (levels are clamped so they never jump).
    let mut levels = Vec::with_capacity(marks.len());
    let mut parent: Vec<Option<usize>> = Vec::with_capacity(marks.len());
    let mut stack: Vec<usize> = Vec::new();
    for (i, m) in marks.iter().enumerate() {
        // At most 32 levels: the reader (pdf::outline) stops there, as other viewers do.
        let lvl = (m.level as usize).min(stack.len()).min(31);
        stack.truncate(lvl);
        parent.push(stack.last().copied());
        levels.push(lvl);
        stack.push(i);
    }
    let children = |p: Option<usize>| -> Vec<usize> { (0..marks.len()).filter(|&i| parent[i] == p).collect() };
    let descendants = |i: usize| -> i64 { (i + 1..marks.len()).take_while(|&j| levels[j] > levels[i]).count() as i64 };
    for (i, m) in marks.iter().enumerate() {
        let sib = children(parent[i]);
        let at = sib.iter().position(|&s| s == i).unwrap_or(0);
        let kids = children(Some(i));
        let page = pages.get(m.page.min(pages.len().saturating_sub(1))).copied();
        let mut d = dictionary! {
            "Title" => pdf_text(if m.title.trim().is_empty() { "Untitled" } else { m.title.trim() }),
            "Parent" => Object::Reference(parent[i].map(|p| ids[p]).unwrap_or(outlines)),
        };
        if let Some(pid) = page {
            d.set("Dest", Object::Array(vec![Object::Reference(pid), Object::Name(b"Fit".to_vec())]));
        }
        if at > 0 {
            d.set("Prev", Object::Reference(ids[sib[at - 1]]));
        }
        if at + 1 < sib.len() {
            d.set("Next", Object::Reference(ids[sib[at + 1]]));
        }
        if let (Some(f), Some(l)) = (kids.first(), kids.last()) {
            d.set("First", Object::Reference(ids[*f]));
            d.set("Last", Object::Reference(ids[*l]));
            d.set("Count", Object::Integer(descendants(i)));
        }
        doc.objects.insert(ids[i], Object::Dictionary(d));
    }
    let top = children(None);
    doc.objects.insert(
        outlines,
        Object::Dictionary(dictionary! {
            "Type" => "Outlines",
            "First" => Object::Reference(ids[top[0]]),
            "Last" => Object::Reference(ids[*top.last().unwrap()]),
            "Count" => Object::Integer(marks.len() as i64),
        }),
    );
    if let Ok(Object::Dictionary(cat)) = doc.get_object_mut(root) {
        cat.set("Outlines", Object::Reference(outlines));
        cat.set("PageMode", Object::Name(b"UseOutlines".to_vec()));
    }
    save(doc)
}

/// A comment on a page: a sticky note, highlight, shape or other markup annotation another reader made or this app added.
#[derive(Debug, Clone, PartialEq)]
pub struct Comment {
    pub page: usize,
    /// Position in the page's annotation list (to edit or delete it).
    pub index: usize,
    pub kind: String,
    pub author: String,
    pub text: String,
    /// Where it is on the page as displayed: left, top (0..1).
    pub x: f32,
    pub y: f32,
}

const MARKUP: [&[u8]; 14] = [b"Text", b"FreeText", b"Highlight", b"Underline", b"StrikeOut", b"Squiggly", b"Square", b"Circle", b"Line", b"Polygon", b"PolyLine", b"Ink", b"Stamp", b"Caret"];

fn annots_of(doc: &Document, page: &Dictionary) -> Vec<Object> {
    match page.get(b"Annots").map(|o| deref(doc, o)) {
        Ok(Object::Array(a)) => a.clone(),
        _ => Vec::new(),
    }
}

/// Every comment in the document, page by page.
pub fn comments(bytes: &[u8]) -> Result<Vec<Comment>, String> {
    let doc = load(bytes)?;
    let mut out = Vec::new();
    for (i, id) in doc.get_pages().values().enumerate() {
        let page = flat_page(&doc, *id)?;
        let rot = rotation_of(&doc, &page);
        let (x0, y0, x1, y1) = visible_box(&doc, &page);
        for (k, a) in annots_of(&doc, &page).iter().enumerate() {
            let Object::Dictionary(d) = deref(&doc, a) else { continue };
            let Ok(kind) = d.get(b"Subtype").and_then(|o| o.as_name()) else { continue };
            if !MARKUP.contains(&kind) {
                continue;
            }
            let s = |key: &[u8]| match d.get(key).map(|o| deref(&doc, o)) {
                Ok(Object::String(b, _)) => text_string(b),
                _ => String::new(),
            };
            let r: Vec<f32> = match d.get(b"Rect").map(|o| deref(&doc, o)) {
                Ok(Object::Array(a)) => a.iter().filter_map(|o| number(deref(&doc, o))).collect(),
                _ => vec![x0, y1, x0, y1],
            };
            let (u, v) = if r.len() == 4 { ((r[0].min(r[2]) - x0) / (x1 - x0).max(1.0), (r[1].max(r[3]) - y0) / (y1 - y0).max(1.0)) } else { (0.0, 1.0) };
            // Back from the unrotated page to the page as displayed.
            let (x, y) = match rot.rem_euclid(360) {
                90 => (v, u),
                180 => (1.0 - u, v),
                270 => (1.0 - v, 1.0 - u),
                _ => (u, 1.0 - v),
            };
            out.push(Comment { page: i, index: k, kind: String::from_utf8_lossy(kind).into_owned(), author: s(b"T"), text: s(b"Contents"), x: x.clamp(0.0, 1.0), y: y.clamp(0.0, 1.0) });
        }
    }
    Ok(out)
}

/// Adds a sticky note at (`x`, `y`) on the page as displayed (0..1, origin top left).
pub fn add_note(bytes: &[u8], page: usize, x: f32, y: f32, text: &str, author: &str) -> Result<Vec<u8>, String> {
    let mut doc = load(bytes)?;
    let id = *doc.get_pages().values().nth(page).ok_or("No such page")?;
    let p = flat_page(&doc, id)?;
    let rot = rotation_of(&doc, &p);
    let (x0, y0, x1, y1) = visible_box(&doc, &p);
    let (u, v) = displayed_to_page(x.clamp(0.0, 1.0), y.clamp(0.0, 1.0), rot);
    // The 20 pt icon stays on the page, whatever the point and the page size.
    let (px, py) = (x0 + u * (x1 - x0), y0 + v * (y1 - y0));
    let (px, py) = (px.min(x1 - 20.0).max(x0), py.max(y0 + 20.0).min(y1));
    let note = doc.add_object(dictionary! {
        "Type" => "Annot", "Subtype" => "Text", "Name" => "Comment",
        "Rect" => vec![Object::Real(px), Object::Real(py - 20.0), Object::Real(px + 20.0), Object::Real(py)],
        "Contents" => pdf_text(text), "T" => pdf_text(author), "M" => Object::string_literal(pdf_date()),
        "C" => vec![Object::Real(1.0), Object::Real(0.82), Object::Real(0.2)], "F" => 4, "Open" => false,
    });
    let mut annots = annots_of(&doc, &doc.get_dictionary(id).map_err(err)?.clone());
    annots.push(Object::Reference(note));
    if let Ok(Object::Dictionary(d)) = doc.get_object_mut(id) {
        d.set("Annots", Object::Array(annots));
    }
    save(doc)
}

/// Changes a comment's text, or deletes it (with its pop-up) when `text` is None.
pub fn edit_comment(bytes: &[u8], page: usize, index: usize, text: Option<&str>) -> Result<Vec<u8>, String> {
    let mut doc = load(bytes)?;
    let id = *doc.get_pages().values().nth(page).ok_or("No such page")?;
    let mut annots = annots_of(&doc, &doc.get_dictionary(id).map_err(err)?.clone());
    let target = annots.get(index).cloned().ok_or("No such comment")?;
    match text {
        Some(t) => {
            let date = pdf_date();
            let set = |d: &mut Dictionary| {
                d.set("Contents", pdf_text(t));
                d.set("M", Object::string_literal(date.clone()));
            };
            match target {
                Object::Reference(r) => {
                    if let Ok(Object::Dictionary(d)) = doc.get_object_mut(r) {
                        set(d);
                    }
                }
                Object::Dictionary(mut d) => {
                    set(&mut d);
                    annots[index] = Object::Dictionary(d);
                }
                _ => {}
            }
        }
        None => {
            let popup = match deref(&doc, &target) {
                Object::Dictionary(d) => d.get(b"Popup").ok().cloned(),
                _ => None,
            };
            annots.remove(index);
            if let Some(Object::Reference(p)) = popup {
                annots.retain(|a| !matches!(a, Object::Reference(r) if *r == p));
            }
        }
    }
    if let Ok(Object::Dictionary(d)) = doc.get_object_mut(id) {
        d.set("Annots", Object::Array(annots));
    }
    save(doc)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn blank(pages: usize) -> Vec<u8> {
        let mut doc = Document::with_version("1.5");
        let pages_id = doc.new_object_id();
        let kids: Vec<Object> = (0..pages)
            .map(|_| {
                let c = doc.add_object(lopdf::Stream::new(Dictionary::new(), b"BT /F1 12 Tf 72 720 Td (Hi) Tj ET".to_vec()));
                Object::Reference(doc.add_object(dictionary! { "Type" => "Page", "Parent" => pages_id, "Contents" => c }))
            })
            .collect();
        doc.objects.insert(pages_id, Object::Dictionary(dictionary! { "Type" => "Pages", "Kids" => kids, "Count" => pages as i64, "MediaBox" => vec![0.into(), 0.into(), 600.into(), 800.into()] }));
        let cat = doc.add_object(dictionary! { "Type" => "Catalog", "Pages" => pages_id });
        doc.trailer.set("Root", cat);
        let mut out = Vec::new();
        doc.save_to(&mut out).unwrap();
        out
    }

    #[test]
    fn crops_visible_box() {
        let out = crop(&blank(2), &[1], 0.1, 0.25, 0.1, 0.0).unwrap();
        let doc = load(&out).unwrap();
        let ids: Vec<_> = doc.get_pages().values().copied().collect();
        assert!(doc.get_dictionary(ids[0]).unwrap().get(b"CropBox").is_err());
        let cb: Vec<f32> = doc.get_dictionary(ids[1]).unwrap().get(b"CropBox").unwrap().as_array().unwrap().iter().filter_map(number).collect();
        assert_eq!(cb, vec![60.0, 0.0, 540.0, 600.0]);
        assert!(crop(&blank(1), &[], 0.5, 0.0, 0.5, 0.0).is_err());
        assert!(crop(&blank(2), &[2], 0.1, 0.0, 0.0, 0.0).is_err(), "a page that is not there");
        assert!(crop(&blank(1), &[], -0.1, 0.0, 0.0, 0.0).is_err());
    }

    #[test]
    fn metadata_round_trip() {
        let out = set_metadata(&blank(1), "Annual report", "Asha Rao", "", "finance, 2026").unwrap();
        let m = metadata(&out).unwrap();
        assert_eq!(m, vec![("Title".into(), "Annual report".into()), ("Author".into(), "Asha Rao".into()), ("Keywords".into(), "finance, 2026".into())]);
        let hi = set_metadata(&out, "वार्षिक रिपोर्ट", "", "", "").unwrap();
        assert_eq!(metadata(&hi).unwrap(), vec![("Title".into(), "वार्षिक रिपोर्ट".into())]);
    }

    #[test]
    fn outline_round_trip() {
        let marks = vec![
            Bookmark { title: "Intro".into(), page: 0, level: 0 },
            Bookmark { title: "Detail".into(), page: 1, level: 1 },
            Bookmark { title: "Deeper".into(), page: 2, level: 2 },
            Bookmark { title: "End".into(), page: 2, level: 0 },
        ];
        let out = set_outline(&blank(3), &marks).unwrap();
        let back = crate::pdf::outline(&out).unwrap();
        let got: Vec<_> = back.iter().map(|e| (e.title.as_str(), e.page, e.level)).collect();
        assert_eq!(got, vec![("Intro", 0, 0), ("Detail", 1, 1), ("Deeper", 2, 2), ("End", 2, 0)]);
        assert!(crate::pdf::outline(&set_outline(&out, &[]).unwrap()).unwrap().is_empty());
    }

    #[test]
    fn notes_add_edit_delete() {
        let out = add_note(&blank(2), 1, 0.25, 0.5, "Check this figure", "Ravi").unwrap();
        let c = comments(&out).unwrap();
        assert_eq!(c.len(), 1);
        assert_eq!((c[0].page, c[0].kind.as_str(), c[0].author.as_str(), c[0].text.as_str()), (1, "Text", "Ravi", "Check this figure"));
        assert!((c[0].x - 0.25).abs() < 0.01 && (c[0].y - 0.5).abs() < 0.01);
        let edited = edit_comment(&out, 1, 0, Some("Fixed — thanks")).unwrap();
        assert_eq!(comments(&edited).unwrap()[0].text, "Fixed — thanks");
        assert!(comments(&edit_comment(&edited, 1, 0, None).unwrap()).unwrap().is_empty());
    }

    #[test]
    fn hostile_annotations_and_outlines() {
        // a note at the far corner stays inside the page
        let out = add_note(&blank(1), 0, 1.0, 1.0, "corner", "").unwrap();
        let c = comments(&out).unwrap();
        assert_eq!(c.len(), 1);
        assert!(c[0].x <= 1.0 && c[0].y <= 1.0 && c[0].x >= 0.0 && c[0].y >= 0.0, "{:?}", (c[0].x, c[0].y));
        assert!(add_note(&blank(1), 5, 0.5, 0.5, "x", "").is_err(), "no such page");
        assert!(edit_comment(&out, 0, 9, Some("x")).is_err(), "no such comment");
        // Annots as an indirect array, with a dangling reference and a non-markup link in it
        let mut doc = load(&blank(1)).unwrap();
        let pid = *doc.get_pages().values().next().unwrap();
        let link = doc.add_object(dictionary! { "Type" => "Annot", "Subtype" => "Link", "Rect" => vec![0.into(), 0.into(), 10.into(), 10.into()] });
        let arr = doc.add_object(Object::Array(vec![Object::Reference((9999, 0)), Object::Reference(link), Object::Null]));
        if let Ok(Object::Dictionary(d)) = doc.get_object_mut(pid) { d.set("Annots", Object::Reference(arr)); }
        let mut b = Vec::new(); doc.save_to(&mut b).unwrap();
        assert!(comments(&b).unwrap().is_empty());
        let n = add_note(&b, 0, 0.5, 0.5, "added", "A").unwrap();
        let c = comments(&n).unwrap();
        assert_eq!(c.len(), 1);
        assert_eq!(c[0].index, 3, "earlier annotations are kept");
        let gone = edit_comment(&n, 0, c[0].index, None).unwrap();
        assert!(comments(&gone).unwrap().is_empty());
        // zero-size page: no crash, no NaN that would break callers
        let mut z = load(&blank(1)).unwrap();
        let zp = *z.get_pages().values().next().unwrap();
        if let Ok(Object::Dictionary(d)) = z.get_object_mut(zp) { d.set("MediaBox", vec![0.into(), 0.into(), 0.into(), 0.into()]); }
        let mut zb = Vec::new(); z.save_to(&mut zb).unwrap();
        let _ = add_note(&zb, 0, 0.5, 0.5, "z", "");
        let _ = crop(&zb, &[], 0.1, 0.1, 0.1, 0.1);
        // deep and odd outlines: levels that jump are clamped, pages past the end point at the last page, blank titles get a name
        let marks: Vec<Bookmark> = (0..1500).map(|i| Bookmark { title: if i % 7 == 0 { "  ".into() } else { format!("B{i} (é) \\ ✓") }, page: i * 3, level: (i % 50) as u32 * 3 }).collect();
        let o = set_outline(&blank(2), &marks).unwrap();
        let back = crate::pdf::outline(&o).unwrap();
        assert_eq!(back.len(), 1500);
        assert!(back.iter().all(|b| b.page <= 1));
        assert!(back.iter().any(|b| b.title == "Untitled"));
        assert!(back.windows(2).all(|w| w[1].level <= w[0].level + 1));
        assert!(back.iter().all(|b| b.level <= 31));
    }
}
