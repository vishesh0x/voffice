//! PDF page operations and scanned-page PDFs, on top of `lopdf`. Replaces the PDFBox calls for merge, subset, organise, rotate
//! and the "photo pages with an invisible text layer" output of the scanner.
//!
//! Dropped on purpose when pages are copied (as PDFBox's `importPage` does): outlines, named destinations, page labels and the
//! structure tree, which point at pages that may no longer exist.

use lopdf::{dictionary, Dictionary, Document, Object, ObjectId, Stream};
use std::collections::BTreeMap;

fn err<E: std::fmt::Display>(e: E) -> String {
    e.to_string()
}

/// Loads a PDF. Encrypted files are opened with `password` (an empty one covers files that only restrict permissions).
fn load_with(bytes: &[u8], password: &str) -> Result<Document, String> {
    let doc = Document::load_mem(bytes).map_err(|e| format!("Not a readable PDF: {e}"))?;
    if !doc.is_encrypted() {
        return Ok(doc);
    }
    // Encrypted files are decrypted while loading (this also unpacks encrypted object streams).
    Document::load_mem_with_options(bytes, lopdf::LoadOptions::with_password(password)).map_err(|_| if password.is_empty() { "This PDF is password protected".to_string() } else { "Incorrect password".to_string() })
}

pub(crate) fn load(bytes: &[u8]) -> Result<Document, String> {
    load_with(bytes, "")
}

pub(crate) fn save(mut doc: Document) -> Result<Vec<u8>, String> {
    doc.prune_objects();
    doc.renumber_objects();
    let mut out = Vec::new();
    doc.save_to(&mut out).map_err(err)?;
    Ok(out)
}

/// Removes the encryption (the output opens without a password).
pub fn unlock(bytes: &[u8], password: &str) -> Result<Vec<u8>, String> {
    save(load_with(bytes, password)?)
}

/// A file ID for documents that have none (needed to derive the encryption key); unique enough, not secret.
fn make_id(bytes: &[u8]) -> Vec<u8> {
    let mut h: u64 = 0xcbf29ce484222325 ^ std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_nanos() as u64).unwrap_or(0);
    let mut out = Vec::with_capacity(16);
    for round in 0..2u64 {
        for &b in bytes.iter().step_by((bytes.len() / 4096).max(1)) {
            h = (h ^ b as u64).wrapping_mul(0x100000001b3);
        }
        h = (h ^ round ^ bytes.len() as u64).wrapping_mul(0x100000001b3);
        out.extend(h.to_le_bytes());
    }
    out
}

/// Encrypts with AES-128: one password opens the file (user and owner password are the same), all permissions stay allowed.
pub fn protect(bytes: &[u8], password: &str) -> Result<Vec<u8>, String> {
    use lopdf::encryption::crypt_filters::{Aes128CryptFilter, CryptFilter};
    use lopdf::{EncryptionState, EncryptionVersion, Permissions};
    use std::sync::Arc;
    if password.is_empty() {
        return Err("A password is needed".into());
    }
    let mut doc = load(bytes)?;
    doc.trailer.remove(b"Encrypt");
    if doc.trailer.get(b"ID").is_err() {
        let id = make_id(bytes);
        let (a, b) = id.split_at(8);
        doc.trailer.set("ID", Object::Array(vec![Object::string_literal(a.to_vec()), Object::string_literal(b.to_vec())]));
    }
    // Object numbers feed the encryption keys, so tidy up first and encrypt last.
    doc.prune_objects();
    doc.renumber_objects();
    let filter: Arc<dyn CryptFilter> = Arc::new(Aes128CryptFilter);
    let version = EncryptionVersion::V4 {
        document: &doc,
        encrypt_metadata: true,
        crypt_filters: BTreeMap::from([(b"StdCF".to_vec(), filter)]),
        stream_filter: b"StdCF".to_vec(),
        string_filter: b"StdCF".to_vec(),
        owner_password: password,
        user_password: password,
        permissions: Permissions::all(),
    };
    let state = EncryptionState::try_from(version).map_err(err)?;
    doc.encrypt(&state).map_err(err)?;
    let mut out = Vec::new();
    doc.save_to(&mut out).map_err(err)?;
    Ok(out)
}

/// Number of pages.
pub fn page_count(bytes: &[u8]) -> Result<usize, String> {
    Ok(load(bytes)?.get_pages().len())
}

pub(crate) fn deref<'a>(doc: &'a Document, o: &'a Object) -> &'a Object {
    match o {
        Object::Reference(id) => doc.get_object(*id).unwrap_or(o),
        _ => o,
    }
}

/// A page's dictionary with the inheritable entries (Resources, MediaBox, CropBox, Rotate) copied in from its ancestors.
pub(crate) fn flat_page(doc: &Document, id: ObjectId) -> Result<Dictionary, String> {
    let mut page = doc.get_dictionary(id).map_err(err)?.clone();
    for key in [&b"Resources"[..], b"MediaBox", b"CropBox", b"Rotate"] {
        if page.has(key) {
            continue;
        }
        let mut parent = page.get(b"Parent").ok().and_then(|p| p.as_reference().ok());
        for _ in 0..32 {
            let Some(pid) = parent else { break };
            let Ok(pd) = doc.get_dictionary(pid) else { break };
            if let Ok(v) = pd.get(key) {
                page.set(key.to_vec(), v.clone());
                break;
            }
            parent = pd.get(b"Parent").ok().and_then(|p| p.as_reference().ok());
        }
    }
    page.remove(b"Parent");
    Ok(page)
}

pub(crate) fn as_i64(o: &Object) -> Option<i64> {
    match o {
        Object::Integer(v) => Some(*v),
        Object::Real(v) => Some(*v as i64),
        _ => None,
    }
}

pub(crate) fn rotation_of(doc: &Document, page: &Dictionary) -> i64 {
    page.get(b"Rotate").ok().map(|o| deref(doc, o)).and_then(as_i64).unwrap_or(0)
}

/// Replaces the document's page tree with `kids` (already added as objects) and drops the entries that point at old pages.
fn set_pages(doc: &mut Document, kids: Vec<ObjectId>, pages_id: ObjectId) -> Result<(), String> {
    for id in &kids {
        if let Ok(Object::Dictionary(d)) = doc.get_object_mut(*id) {
            d.set("Parent", Object::Reference(pages_id));
        }
    }
    let count = kids.len() as i64;
    doc.objects.insert(
        pages_id,
        Object::Dictionary(dictionary! { "Type" => "Pages", "Kids" => kids.into_iter().map(Object::Reference).collect::<Vec<_>>(), "Count" => count }),
    );
    let root = doc.trailer.get(b"Root").map_err(err)?.as_reference().map_err(err)?;
    let cat = doc.get_object_mut(root).map_err(err)?.as_dict_mut().map_err(err)?;
    cat.set("Pages", Object::Reference(pages_id));
    for k in ["Outlines", "Names", "Dests", "OpenAction", "PageLabels", "StructTreeRoot", "Threads", "AA"] {
        cat.remove(k.as_bytes());
    }
    Ok(())
}

/// Annotations keep a `/P` back reference to their page; after copying it would keep the old page alive, so it is dropped.
fn strip_back_refs(doc: &mut Document, page_ids: &[ObjectId]) {
    let mut annots: Vec<ObjectId> = Vec::new();
    for id in page_ids {
        let Ok(page) = doc.get_dictionary(*id) else { continue };
        let Ok(a) = page.get(b"Annots") else { continue };
        let list = match deref(doc, a) {
            Object::Array(v) => v.clone(),
            _ => continue,
        };
        annots.extend(list.iter().filter_map(|o| o.as_reference().ok()));
    }
    for id in annots {
        if let Ok(Object::Dictionary(d)) = doc.get_object_mut(id) {
            d.remove(b"P");
        }
    }
}

/// One output page of [`organize`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PageEdit {
    /// Zero-based source page, or `None` for a blank page the size of the previous page (A4 at the start).
    pub src: Option<usize>,
    /// Extra clockwise rotation in degrees.
    pub rotation: i32,
}

/// Reorder, rotate, delete, duplicate and insert blank pages. A page listed twice becomes two independent pages.
pub fn organize(bytes: &[u8], edits: &[PageEdit]) -> Result<Vec<u8>, String> {
    let mut doc = load(bytes)?;
    let order: Vec<ObjectId> = doc.get_pages().values().copied().collect();
    let pages_id = doc.new_object_id();
    let mut kids = Vec::with_capacity(edits.len());
    let mut last_box = Object::Array(vec![0.into(), 0.into(), 595.into(), 842.into()]);
    for e in edits {
        let page = match e.src {
            Some(i) => {
                let id = *order.get(i).ok_or_else(|| format!("page {} does not exist", i + 1))?;
                let mut d = flat_page(&doc, id)?;
                let rot = (rotation_of(&doc, &d) + e.rotation as i64).rem_euclid(360);
                d.set("Rotate", rot);
                if let Ok(b) = d.get(b"MediaBox") {
                    last_box = deref(&doc, b).clone();
                }
                d
            }
            None => dictionary! { "Type" => "Page", "MediaBox" => last_box.clone(), "Resources" => Dictionary::new() },
        };
        kids.push(doc.add_object(page));
    }
    strip_back_refs(&mut doc, &kids);
    set_pages(&mut doc, kids, pages_id)?;
    save(doc)
}

/// Turns every page by `degrees` (a multiple of 90, clockwise).
pub fn rotate_all(bytes: &[u8], degrees: i32) -> Result<Vec<u8>, String> {
    let n = page_count(bytes)?;
    organize(bytes, &(0..n).map(|i| PageEdit { src: Some(i), rotation: degrees }).collect::<Vec<_>>())
}

/// Keeps the listed pages, in that order.
pub fn subset(bytes: &[u8], pages: &[usize]) -> Result<Vec<u8>, String> {
    organize(bytes, &pages.iter().map(|&i| PageEdit { src: Some(i), rotation: 0 }).collect::<Vec<_>>())
}

/// Appends the documents one after another.
pub fn merge(parts: &[Vec<u8>]) -> Result<Vec<u8>, String> {
    let mut target = Document::with_version("1.7");
    let mut next_id = 1u32;
    let mut page_ids: Vec<ObjectId> = Vec::new();
    for bytes in parts {
        let mut d = load(bytes)?;
        d.renumber_objects_with(next_id);
        next_id = d.max_id + 1;
        let pages: Vec<ObjectId> = d.get_pages().values().copied().collect();
        let mut flat: BTreeMap<ObjectId, Dictionary> = BTreeMap::new();
        for id in &pages {
            flat.insert(*id, flat_page(&d, *id)?);
        }
        for (id, obj) in std::mem::take(&mut d.objects) {
            let kind = obj.type_name().unwrap_or(b"");
            if kind == b"Catalog" || kind == b"Pages" {
                continue;
            }
            target.objects.insert(id, obj);
        }
        for (id, dict) in flat {
            target.objects.insert(id, Object::Dictionary(dict));
        }
        page_ids.extend(pages);
    }
    target.max_id = next_id;
    let pages_id = target.new_object_id();
    let catalog = target.add_object(dictionary! { "Type" => "Catalog", "Pages" => pages_id });
    target.trailer.set("Root", Object::Reference(catalog));
    strip_back_refs(&mut target, &page_ids);
    set_pages(&mut target, page_ids, pages_id)?;
    save(target)
}

// ------------------------------------------------------------------ text overlays

/// Keeps what Helvetica (WinAnsi) can show; anything else becomes `?`.
fn latin1_lossy(s: &str) -> String {
    s.chars().map(|c| if (32..127).contains(&(c as u32)) || (160..=255).contains(&(c as u32)) { c } else { '?' }).collect()
}

pub(crate) fn number(o: &Object) -> Option<f32> {
    match o {
        Object::Integer(v) => Some(*v as f32),
        Object::Real(v) => Some(*v),
        _ => None,
    }
}

/// (left, bottom, width, height) of the page's media box, default A4.
pub(crate) fn page_rect(doc: &Document, page: &Dictionary) -> (f32, f32, f32, f32) {
    let vals: Vec<f32> = match page.get(b"MediaBox").ok().map(|o| deref(doc, o)) {
        Some(Object::Array(a)) => a.iter().filter_map(|o| number(deref(doc, o))).collect(),
        _ => Vec::new(),
    };
    if vals.len() == 4 {
        let (x0, x1) = (vals[0].min(vals[2]), vals[0].max(vals[2]));
        let (y0, y1) = (vals[1].min(vals[3]), vals[1].max(vals[3]));
        (x0, y0, x1 - x0, y1 - y0)
    } else {
        (0.0, 0.0, 595.0, 842.0)
    }
}

/// What to draw on one page, and the resources it needs (name, object).
#[derive(Default)]
pub(crate) struct Overlay {
    pub(crate) content: Vec<u8>,
    pub(crate) gstates: Vec<(String, ObjectId)>,
    pub(crate) xobjects: Vec<(String, ObjectId)>,
}

/// Resource dictionary `key` of `res` as an owned dictionary (resolving a reference), empty if absent.
pub(crate) fn sub_dict(doc: &Document, res: &Dictionary, key: &[u8]) -> Dictionary {
    match res.get(key).ok().map(|o| deref(doc, o)) {
        Some(Object::Dictionary(d)) => d.clone(),
        _ => Dictionary::new(),
    }
}

/// Draws on top of the pages for which `draw(doc, page_rect, page_index, page_count)` returns something. The existing content is wrapped
/// in `q` ... `Q` so it cannot leak state into the overlay. `font` is made available as `/DocF` on every page.
pub(crate) fn overlay_pages(
    bytes: &[u8],
    font: Option<&str>,
    draw: impl FnMut(&mut Document, (f32, f32, f32, f32), usize, usize) -> Option<Overlay>,
) -> Result<Vec<u8>, String> {
    let mut doc = load(bytes)?;
    overlay_doc(&mut doc, font, draw)?;
    save(doc)
}

/// [`overlay_pages`] on an open document.
pub(crate) fn overlay_doc(
    doc: &mut Document,
    font: Option<&str>,
    mut draw: impl FnMut(&mut Document, (f32, f32, f32, f32), usize, usize) -> Option<Overlay>,
) -> Result<(), String> {
    let ids: Vec<ObjectId> = doc.get_pages().values().copied().collect();
    let font_id = font.map(|name| doc.add_object(dictionary! { "Type" => "Font", "Subtype" => "Type1", "BaseFont" => name, "Encoding" => "WinAnsiEncoding" }));
    let total = ids.len();
    for (i, id) in ids.iter().enumerate() {
        let page = flat_page(doc, *id)?;
        let rect = page_rect(doc, &page);
        let Some(ov) = draw(doc, rect, i, total) else { continue };
        let mut res = sub_dict(doc, &page, b"Resources");
        for (key, entries) in [(&b"Font"[..], font_id.map(|f| vec![("DocF".to_string(), f)]).unwrap_or_default()), (b"ExtGState", ov.gstates), (b"XObject", ov.xobjects)] {
            if entries.is_empty() {
                continue;
            }
            let mut d = sub_dict(doc, &res, key);
            for (name, oid) in entries {
                d.set(name, Object::Reference(oid));
            }
            res.set(key.to_vec(), Object::Dictionary(d));
        }
        let existing: Vec<Object> = match page.get(b"Contents").ok() {
            Some(Object::Array(a)) => a.clone(),
            Some(o @ Object::Reference(_)) => match deref(doc, o) {
                Object::Array(a) => a.clone(),
                _ => vec![o.clone()],
            },
            _ => Vec::new(),
        };
        let open = doc.add_object(Stream::new(Dictionary::new(), b"q\n".to_vec()));
        let mut tail = b"Q\n".to_vec();
        tail.extend(ov.content);
        let close = doc.add_object(Stream::new(Dictionary::new(), tail));
        let mut contents = vec![Object::Reference(open)];
        contents.extend(existing);
        contents.push(Object::Reference(close));
        if let Ok(Object::Dictionary(d)) = doc.get_object_mut(*id) {
            d.set("Resources", Object::Dictionary(res));
            d.set("Contents", Object::Array(contents));
        }
    }
    Ok(())
}

/// A pale diagonal text across every page (45 degrees, 16 % opaque).
pub fn watermark(bytes: &[u8], text: &str) -> Result<Vec<u8>, String> {
    let text = latin1_lossy(text);
    let n = text.chars().count().max(4) as f32;
    let mut gs: Option<ObjectId> = None;
    overlay_pages(bytes, Some("Helvetica-Bold"), |doc, (x0, y0, w, h), _, _| {
        let g = *gs.get_or_insert_with(|| doc.add_object(dictionary! { "Type" => "ExtGState", "ca" => Object::Real(0.16) }));
        let size = (w / (n * 0.62)).clamp(24.0, 110.0);
        let c = std::f32::consts::FRAC_1_SQRT_2;
        let mut o = format!("q /DocGS gs 0.35 0.35 0.35 rg BT /DocF {} Tf {c:.5} {c:.5} {:.5} {c:.5} {} {} Tm (", f2(size), -c, f2(x0 + w * 0.18), f2(y0 + h * 0.28)).into_bytes();
        o.extend(literal(&text));
        o.extend(b") Tj ET Q\n");
        Some(Overlay { content: o, gstates: vec![("DocGS".into(), g)], ..Default::default() })
    })
}

/// "n / total" centred near the bottom of every page.
pub fn page_numbers(bytes: &[u8]) -> Result<Vec<u8>, String> {
    overlay_pages(bytes, Some("Helvetica"), |_, (x0, y0, w, _), i, total| {
        let content = format!("q 0.31 0.31 0.31 rg BT /DocF 10 Tf {} {} Td ({} / {total}) Tj ET Q\n", f2(x0 + w / 2.0 - 14.0), f2(y0 + 22.0), i + 1).into_bytes();
        Some(Overlay { content, ..Default::default() })
    })
}

/// A freehand stroke in page space (0..1, origin top left).
#[derive(Debug, Clone)]
pub struct Stroke {
    pub pts: Vec<(f32, f32)>,
    pub argb: u32,
    pub width_pt: f32,
    pub alpha: f32,
}

/// A picture (for example a signature) placed on a page: centre and width are fractions of the page (0..1, origin top left).
#[derive(Debug, Clone)]
pub struct Stamp {
    /// Straight (not premultiplied) RGBA, `width * height * 4` bytes.
    pub rgba: Vec<u8>,
    pub width: u32,
    pub height: u32,
    pub cx: f32,
    pub cy: f32,
    pub w: f32,
}

/// The annotations of one page.
#[derive(Debug, Clone, Default)]
pub struct PageMarks {
    pub strokes: Vec<Stroke>,
    pub stamps: Vec<Stamp>,
}

/// Image XObject for straight RGBA pixels: Flate-compressed RGB plus a gray soft mask when any pixel is not opaque.
fn rgba_image(doc: &mut Document, s: &Stamp) -> Result<ObjectId, String> {
    rgba_xobject(doc, &s.rgba, s.width, s.height)
}

/// Image XObject for straight RGBA pixels (`width * height * 4` bytes).
pub(crate) fn rgba_xobject(doc: &mut Document, rgba: &[u8], width: u32, height: u32) -> Result<ObjectId, String> {
    struct S<'a> { rgba: &'a [u8], width: u32, height: u32 }
    let s = S { rgba, width, height };
    let n = s.width as usize * s.height as usize;
    if s.width == 0 || s.height == 0 || s.rgba.len() < n * 4 {
        return Err("stamp pixels do not match the image size".into());
    }
    let rgb: Vec<u8> = s.rgba.chunks_exact(4).take(n).flat_map(|p| [p[0], p[1], p[2]]).collect();
    let alpha: Vec<u8> = s.rgba.chunks_exact(4).take(n).map(|p| p[3]).collect();
    let dict = |cs: &str| dictionary! { "Type" => "XObject", "Subtype" => "Image", "Width" => s.width as i64, "Height" => s.height as i64, "ColorSpace" => cs, "BitsPerComponent" => 8 };
    let mut img = Stream::new(dict("DeviceRGB"), rgb);
    if alpha.iter().any(|&a| a != 255) {
        let mut mask = Stream::new(dict("DeviceGray"), alpha);
        mask.compress().map_err(err)?;
        let mask_id = doc.add_object(mask);
        img.dict.set("SMask", Object::Reference(mask_id));
    }
    img.compress().map_err(err)?;
    Ok(doc.add_object(img))
}

/// Burns strokes and stamps into the pages. `marks` maps a zero-based page index to what to draw there.
pub fn annotate(bytes: &[u8], marks: &BTreeMap<usize, PageMarks>) -> Result<Vec<u8>, String> {
    // The same picture on many pages (a watermark, a signature on every page) is stored once and shared.
    let mut embedded: Vec<(u64, u32, u32, ObjectId)> = Vec::new();
    overlay_pages(bytes, None, |doc, (x0, y0, w, h), i, _| {
        let m = marks.get(&i)?;
        let mut ov = Overlay::default();
        let mut alphas: Vec<(u32, String)> = Vec::new();
        for s in m.strokes.iter().filter(|s| s.pts.len() >= 2) {
            let bits = s.alpha.to_bits();
            let name = match alphas.iter().find(|a| a.0 == bits) {
                Some(a) => a.1.clone(),
                None => {
                    let name = format!("DocGS{}", alphas.len());
                    let id = doc.add_object(dictionary! { "Type" => "ExtGState", "CA" => Object::Real(s.alpha) });
                    ov.gstates.push((name.clone(), id));
                    alphas.push((bits, name.clone()));
                    name
                }
            };
            let c = |shift: u32| ((s.argb >> shift) & 255) as f32 / 255.0;
            let pt = |p: &(f32, f32)| format!("{} {}", f2(x0 + p.0 * w), f2(y0 + (1.0 - p.1) * h));
            ov.content.extend(format!("q /{name} gs {:.4} {:.4} {:.4} RG {} w 1 J 1 j {} m ", c(16), c(8), c(0), f2(s.width_pt), pt(&s.pts[0])).bytes());
            for p in &s.pts[1..] {
                ov.content.extend(format!("{} l ", pt(p)).bytes());
            }
            ov.content.extend(b"S Q\n");
        }
        for (k, st) in m.stamps.iter().enumerate() {
            let key = {
                use std::hash::{Hash, Hasher};
                let mut hs = std::collections::hash_map::DefaultHasher::new();
                st.rgba.hash(&mut hs);
                hs.finish()
            };
            let id = match embedded.iter().find(|e| e.0 == key && e.1 == st.width && e.2 == st.height) {
                Some(e) => e.3,
                None => {
                    let Ok(id) = rgba_image(doc, st) else { continue };
                    embedded.push((key, st.width, st.height, id));
                    id
                }
            };
            let name = format!("DocIm{k}");
            let sw = st.w * w;
            let sh = sw * st.height as f32 / st.width as f32;
            ov.content.extend(format!("q {} 0 0 {} {} {} cm /{name} Do Q\n", f2(sw), f2(sh), f2(x0 + st.cx * w - sw / 2.0), f2(y0 + (1.0 - st.cy) * h - sh / 2.0)).bytes());
            ov.xobjects.push((name, id));
        }
        Some(ov)
    })
}

/// Replaces whole pages by pictures of them (a redaction burns the black boxes into the raster, so nothing underneath survives). Each entry
/// is a zero-based page and a JPEG of the page as displayed. The page keeps its object number, so links and bookmarks still work, but
/// its old content, annotations and form widgets are gone. The AcroForm is removed because its fields may have belonged to replaced pages.
pub fn replace_pages_with_jpegs(bytes: &[u8], pages: &[(usize, Vec<u8>)]) -> Result<Vec<u8>, String> {
    let mut doc = load(bytes)?;
    let ids: Vec<ObjectId> = doc.get_pages().values().copied().collect();
    for (index, jpeg) in pages {
        let id = *ids.get(*index).ok_or_else(|| format!("page {} does not exist", index + 1))?;
        let (w, h, comps) = jpeg_info(jpeg)?;
        let cs = match comps {
            1 => "DeviceGray",
            3 => "DeviceRGB",
            _ => return Err("only gray and RGB JPEGs are supported".into()),
        };
        let old = flat_page(&doc, id)?;
        let (_, _, bw, bh) = page_rect(&doc, &old);
        let turned = rotation_of(&doc, &old).rem_euclid(180) != 0;
        let (pw, ph) = if turned { (bh, bw) } else { (bw, bh) };
        let mut image = Stream::new(
            dictionary! { "Type" => "XObject", "Subtype" => "Image", "Width" => w as i64, "Height" => h as i64, "ColorSpace" => cs, "BitsPerComponent" => 8, "Filter" => "DCTDecode" },
            jpeg.clone(),
        );
        image.allows_compression = false;
        let image_id = doc.add_object(image);
        let contents = doc.add_object(Stream::new(Dictionary::new(), format!("q {} 0 0 {} 0 0 cm /Im0 Do Q\n", f2(pw), f2(ph)).into_bytes()));
        let parent = old_parent(&doc, id);
        let mut page = dictionary! {
            "Type" => "Page",
            "MediaBox" => vec![0.into(), 0.into(), Object::Real(pw), Object::Real(ph)],
            "Resources" => dictionary! { "XObject" => dictionary! { "Im0" => image_id } },
            "Contents" => contents,
        };
        if let Some(p) = parent {
            page.set("Parent", Object::Reference(p));
        }
        doc.objects.insert(id, Object::Dictionary(page));
    }
    if !pages.is_empty() {
        if let Ok(root) = doc.trailer.get(b"Root").and_then(|r| r.as_reference()) {
            if let Ok(Object::Dictionary(cat)) = doc.get_object_mut(root) {
                cat.remove(b"AcroForm");
            }
        }
    }
    save(doc)
}

fn old_parent(doc: &Document, id: ObjectId) -> Option<ObjectId> {
    doc.get_dictionary(id).ok()?.get(b"Parent").ok()?.as_reference().ok()
}

// ------------------------------------------------------------------ scanned pages

/// A recognised line of text in image pixels, written invisibly over the picture.
#[derive(Debug, Clone)]
pub struct OcrLine {
    pub text: String,
    pub l: i32,
    pub t: i32,
    pub r: i32,
    pub b: i32,
}

/// Width, height and colour components of a baseline or progressive JPEG.
fn jpeg_info(d: &[u8]) -> Result<(u32, u32, u8), String> {
    if d.len() < 4 || d[0] != 0xFF || d[1] != 0xD8 {
        return Err("not a JPEG".into());
    }
    let mut i = 2;
    while i + 4 <= d.len() {
        if d[i] != 0xFF {
            i += 1;
            continue;
        }
        let m = d[i + 1];
        if m == 0xFF {
            i += 1;
            continue;
        }
        if m == 0xD8 || m == 0x01 || (0xD0..=0xD7).contains(&m) {
            i += 2;
            continue;
        }
        let len = u16::from_be_bytes([d[i + 2], d[i + 3]]) as usize;
        if matches!(m, 0xC0..=0xC3 | 0xC5..=0xC7 | 0xC9..=0xCB | 0xCD..=0xCF) {
            if i + 10 > d.len() {
                break;
            }
            let h = u16::from_be_bytes([d[i + 5], d[i + 6]]) as u32;
            let w = u16::from_be_bytes([d[i + 7], d[i + 8]]) as u32;
            return Ok((w, h, d[i + 9]));
        }
        i += 2 + len;
    }
    Err("JPEG header not found".into())
}

pub(crate) fn f2(v: f32) -> String {
    format!("{v:.2}")
}

fn is_latin(s: &str) -> bool {
    s.chars().all(|c| (c as u32) < 127 && (c as u32) >= 32 || (160..=255).contains(&(c as u32)))
}

/// Latin-1 text as a PDF string literal body (escaped).
pub(crate) fn literal(s: &str) -> Vec<u8> {
    let mut o = Vec::new();
    for c in s.chars() {
        let b = c as u32 as u8;
        match b {
            b'(' | b')' | b'\\' => o.extend([b'\\', b]),
            32..=126 => o.push(b),
            _ => o.extend(format!("\\{b:03o}").bytes()),
        }
    }
    o
}

/// Builds a PDF of scanned pages: a JPEG per page, optionally with an invisible text layer so the PDF can be searched.
pub struct ScanPdf {
    doc: Document,
    pages_id: ObjectId,
    kids: Vec<ObjectId>,
    helvetica: Option<ObjectId>,
    unicode_font: Option<(ObjectId, ObjectId)>, // (Type0 font, its ToUnicode stream slot)
    codes: BTreeMap<u32, u32>,
}

impl Default for ScanPdf {
    fn default() -> Self {
        Self::new()
    }
}

impl ScanPdf {
    pub fn new() -> Self {
        let mut doc = Document::with_version("1.5");
        let pages_id = doc.new_object_id();
        ScanPdf { doc, pages_id, kids: Vec::new(), helvetica: None, unicode_font: None, codes: BTreeMap::new() }
    }

    pub fn page_count(&self) -> usize {
        self.kids.len()
    }

    fn helvetica(&mut self) -> ObjectId {
        *self.helvetica.get_or_insert_with(|| {
            self.doc.add_object(dictionary! { "Type" => "Font", "Subtype" => "Type1", "BaseFont" => "Helvetica", "Encoding" => "WinAnsiEncoding" })
        })
    }

    /// Font for any script: Identity-H, not embedded, with a ToUnicode map filled in by [`finish`](Self::finish).
    fn unicode_font(&mut self) -> ObjectId {
        if let Some((f, _)) = self.unicode_font {
            return f;
        }
        let desc = self.doc.add_object(dictionary! {
            "Type" => "FontDescriptor", "FontName" => "DocumentsOCR", "Flags" => 4,
            "FontBBox" => vec![0.into(), 0.into(), 1000.into(), 1000.into()],
            "ItalicAngle" => 0, "Ascent" => 800, "Descent" => -200, "CapHeight" => 700, "StemV" => 80,
        });
        let cid = self.doc.add_object(dictionary! {
            "Type" => "Font", "Subtype" => "CIDFontType2", "BaseFont" => "DocumentsOCR",
            "CIDSystemInfo" => dictionary! { "Registry" => Object::string_literal("Adobe"), "Ordering" => Object::string_literal("Identity"), "Supplement" => 0 },
            "FontDescriptor" => desc, "DW" => 1000, "CIDToGIDMap" => "Identity",
        });
        let font = self.doc.add_object(dictionary! {
            "Type" => "Font", "Subtype" => "Type0", "BaseFont" => "DocumentsOCR", "Encoding" => "Identity-H", "DescendantFonts" => vec![Object::Reference(cid)],
        });
        let tou = self.doc.new_object_id();
        self.unicode_font = Some((font, tou));
        font
    }

    /// Adds one page. `a4` centres the picture on an A4 sheet, otherwise the page takes the picture's aspect ratio (595 pt wide).
    pub fn add_jpeg_page(&mut self, jpeg: &[u8], a4: bool, lines: &[OcrLine]) -> Result<(), String> {
        let (w, h, comps) = jpeg_info(jpeg)?;
        let cs = match comps {
            1 => "DeviceGray",
            3 => "DeviceRGB",
            _ => return Err("only gray and RGB JPEGs are supported".into()),
        };
        let (wf, hf) = (w as f32, h as f32);
        let pw = 595.0f32;
        let ph = if a4 { 842.0 } else { pw * hf / wf };
        let sc = if a4 { (pw / wf).min(ph / hf) } else { pw / wf };
        let (iw, ih) = (wf * sc, hf * sc);
        let (ox, oy) = ((pw - iw) / 2.0, (ph - ih) / 2.0);

        let mut image = Stream::new(
            dictionary! { "Type" => "XObject", "Subtype" => "Image", "Width" => w as i64, "Height" => h as i64, "ColorSpace" => cs, "BitsPerComponent" => 8, "Filter" => "DCTDecode" },
            jpeg.to_vec(),
        );
        image.allows_compression = false;
        let image_id = self.doc.add_object(image);

        let mut content = format!("q {} 0 0 {} {} {} cm /Im0 Do Q\n", f2(iw), f2(ih), f2(ox), f2(ph - oy - ih)).into_bytes();
        let mut fonts = Dictionary::new();
        for l in lines {
            let text = l.text.trim();
            if text.is_empty() {
                continue;
            }
            let size = (((l.b - l.t) as f32) * sc * 0.82).clamp(4.0, 60.0);
            let x = ox + l.l as f32 * sc;
            let y = ph - (oy + l.b as f32 * sc) + size * 0.2;
            if is_latin(text) {
                let f = self.helvetica();
                fonts.set("F1", Object::Reference(f));
                content.extend(format!("BT 3 Tr /F1 {} Tf {} {} Td (", f2(size), f2(x), f2(y)).bytes());
                content.extend(literal(text));
                content.extend(b") Tj ET\n");
            } else {
                let mut hex = String::new();
                let mut n = 0usize;
                for ch in text.chars() {
                    let next = self.codes.len() as u32 + 1;
                    let code = *self.codes.entry(ch as u32).or_insert(next);
                    if code <= 0xFFFF {
                        hex += &format!("{code:04X}");
                        n += 1;
                    }
                }
                if n == 0 {
                    continue;
                }
                let f = self.unicode_font();
                fonts.set("OcrF", Object::Reference(f));
                let width = (l.r - l.l) as f32 * sc;
                let hs = (width / (n as f32 * size) * 100.0).clamp(5.0, 400.0);
                content.extend(format!("q BT 3 Tr /OcrF {} Tf {} Tz {} {} Td <{hex}> Tj ET Q\n", f2(size), f2(hs), f2(x), f2(y)).bytes());
            }
        }
        let contents = self.doc.add_object(Stream::new(Dictionary::new(), content));
        let mut res = dictionary! { "XObject" => dictionary! { "Im0" => image_id } };
        if !fonts.is_empty() {
            res.set("Font", Object::Dictionary(fonts));
        }
        let page = self.doc.add_object(dictionary! {
            "Type" => "Page", "Parent" => self.pages_id,
            "MediaBox" => vec![0.into(), 0.into(), Object::Real(pw), Object::Real(ph)],
            "Resources" => res, "Contents" => contents,
        });
        self.kids.push(page);
        Ok(())
    }

    /// ToUnicode CMap for every character used so far (shared by all pages).
    fn cmap(&self) -> String {
        let mut sb = String::from("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n");
        let mut entries: Vec<(u32, u32)> = self.codes.iter().map(|(&cp, &code)| (code, cp)).collect();
        entries.sort();
        for chunk in entries.chunks(100) {
            sb += &format!("{} beginbfchar\n", chunk.len());
            for &(code, cp) in chunk {
                let ch = char::from_u32(cp).unwrap_or('\u{FFFD}');
                let utf16: String = ch.encode_utf16(&mut [0; 2]).iter().map(|u| format!("{u:04X}")).collect();
                sb += &format!("<{code:04X}> <{utf16}>\n");
            }
            sb += "endbfchar\n";
        }
        sb + "endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n"
    }

    /// Finishes the document and returns the PDF bytes.
    pub fn finish(mut self) -> Result<Vec<u8>, String> {
        if let Some((font, tou)) = self.unicode_font {
            let stream = Stream::new(Dictionary::new(), self.cmap().into_bytes());
            self.doc.objects.insert(tou, Object::Stream(stream));
            if let Ok(Object::Dictionary(f)) = self.doc.get_object_mut(font) {
                f.set("ToUnicode", Object::Reference(tou));
            }
        }
        let kids: Vec<Object> = self.kids.iter().map(|&k| Object::Reference(k)).collect();
        let n = kids.len() as i64;
        self.doc.objects.insert(self.pages_id, Object::Dictionary(dictionary! { "Type" => "Pages", "Kids" => kids, "Count" => n }));
        let catalog = self.doc.add_object(dictionary! { "Type" => "Catalog", "Pages" => self.pages_id });
        self.doc.trailer.set("Root", Object::Reference(catalog));
        let mut out = Vec::new();
        self.doc.save_to(&mut out).map_err(err)?;
        Ok(out)
    }
}

// ------------------------------------------------------------------ embedded images (recompression)

/// An image XObject found in a PDF.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ImageInfo {
    /// Object number; pass it to [`PdfImages::pixels`] and [`PdfImages::replace`].
    pub id: u32,
    pub width: u32,
    pub height: u32,
    /// True when the stream is a JPEG file, false for raw 8-bit pixels.
    pub jpeg: bool,
    /// 1 (gray) or 3 (RGB).
    pub comps: u32,
    /// False for masks, stencils, images with a soft mask, `/Decode` arrays, indexed or CMYK colour and anything else that could not be
    /// swapped for a plain JPEG without changing how the page looks.
    pub recompressible: bool,
}

/// Pixels of an image: the JPEG file itself, or raw interleaved 8-bit samples (`width * height * comps` bytes).
#[derive(Debug, Clone)]
pub struct ImagePixels {
    pub width: u32,
    pub height: u32,
    pub comps: u32,
    pub jpeg: bool,
    pub data: Vec<u8>,
}

/// Lists the images of a PDF and swaps them for recompressed JPEGs, leaving text, vectors and links untouched.
pub struct PdfImages {
    doc: Document,
    ids: BTreeMap<u32, ObjectId>,
    infos: Vec<ImageInfo>,
}

fn color_comps(doc: &Document, dict: &Dictionary) -> Option<u32> {
    match dict.get(b"ColorSpace").ok().map(|o| deref(doc, o))? {
        Object::Name(n) => match n.as_slice() {
            b"DeviceGray" | b"CalGray" => Some(1),
            b"DeviceRGB" | b"CalRGB" => Some(3),
            _ => None,
        },
        Object::Array(a) => match a.first().map(|o| deref(doc, o)) {
            Some(Object::Name(n)) if n == b"ICCBased" => {
                let Some(Object::Stream(s)) = a.get(1).map(|o| deref(doc, o)) else { return None };
                match s.dict.get(b"N").ok().and_then(as_i64) {
                    Some(1) => Some(1),
                    Some(3) => Some(3),
                    _ => None,
                }
            }
            Some(Object::Name(n)) if n == b"CalGray" => Some(1),
            Some(Object::Name(n)) if n == b"CalRGB" => Some(3),
            _ => None,
        },
        _ => None,
    }
}

/// The JPEG file of a stream filtered by DCTDecode, possibly wrapped in ASCII85, Flate or LZW (as some producers write it).
fn jpeg_of(s: &Stream) -> Option<Vec<u8>> {
    let filters: Vec<Vec<u8>> = s.filters().ok()?.iter().map(|n| n.to_vec()).collect();
    if filters.last().map(|f| f.as_slice()) != Some(b"DCTDecode") {
        return None;
    }
    let wrappers = &filters[..filters.len() - 1];
    if wrappers.is_empty() {
        return Some(s.content.clone());
    }
    if !wrappers.iter().all(|f| matches!(f.as_slice(), b"FlateDecode" | b"LZWDecode" | b"ASCII85Decode")) {
        return None;
    }
    let mut copy = s.clone();
    copy.dict.set("Filter", Object::Array(wrappers.iter().map(|f| Object::Name(f.clone())).collect()));
    copy.dict.remove(b"DecodeParms");
    copy.decompressed_content().ok()
}

fn describe_image(doc: &Document, id: ObjectId) -> Option<ImageInfo> {
    let Ok(Object::Stream(s)) = doc.get_object(id) else { return None };
    let dict = &s.dict;
    let int = |k: &[u8]| dict.get(k).ok().map(|o| deref(doc, o)).and_then(as_i64).unwrap_or(0).max(0) as u32;
    let (width, height) = (int(b"Width"), int(b"Height"));
    let flag = |k: &[u8]| matches!(dict.get(k).ok().map(|o| deref(doc, o)), Some(Object::Boolean(true)));
    let masked = flag(b"ImageMask") || dict.has(b"SMask") || dict.has(b"Mask") || dict.has(b"Decode");
    let filters: Vec<Vec<u8>> = s.filters().map(|f| f.iter().map(|n| n.to_vec()).collect()).unwrap_or_default();
    let jpeg_bytes = jpeg_of(s);
    let jpeg = jpeg_bytes.is_some();
    let raw_filters = filters.iter().all(|f| matches!(f.as_slice(), b"FlateDecode" | b"LZWDecode" | b"ASCII85Decode"));
    let tiff_predictor = dict.get(b"DecodeParms").ok().map(|o| deref(doc, o)).and_then(|o| o.as_dict().ok()).and_then(|d| d.get(b"Predictor").ok()).and_then(as_i64) == Some(2);
    let (comps, ok) = if jpeg {
        match jpeg_bytes.as_deref().map(jpeg_info) {
            Some(Ok((_, _, c @ (1 | 3)))) => (c as u32, true),
            _ => (0, false),
        }
    } else if raw_filters && !tiff_predictor && int(b"BitsPerComponent") == 8 {
        match color_comps(doc, dict) {
            Some(c) => (c, true),
            None => (0, false),
        }
    } else {
        (0, false)
    };
    Some(ImageInfo { id: id.0, width, height, jpeg, comps, recompressible: ok && !masked && width > 0 && height > 0 })
}

fn find_images(doc: &Document, res: &Dictionary, depth: usize, seen: &mut std::collections::BTreeSet<ObjectId>, out: &mut Vec<ObjectId>) {
    for (_, v) in sub_dict(doc, res, b"XObject").iter() {
        let Object::Reference(id) = v else { continue };
        if !seen.insert(*id) {
            continue;
        }
        let Ok(Object::Stream(s)) = doc.get_object(*id) else { continue };
        match s.dict.get(b"Subtype").ok().and_then(|o| o.as_name().ok()) {
            Some(b"Image") => out.push(*id),
            Some(b"Form") if depth < 3 => find_images(doc, &sub_dict(doc, &s.dict, b"Resources"), depth + 1, seen, out),
            _ => {}
        }
    }
}

impl PdfImages {
    pub fn open(bytes: &[u8]) -> Result<Self, String> {
        let doc = load(bytes)?;
        let mut seen = std::collections::BTreeSet::new();
        let mut found = Vec::new();
        for id in doc.get_pages().values() {
            let page = flat_page(&doc, *id)?;
            find_images(&doc, &sub_dict(&doc, &page, b"Resources"), 0, &mut seen, &mut found);
        }
        let ids = found.iter().map(|id| (id.0, *id)).collect();
        let infos = found.iter().filter_map(|id| describe_image(&doc, *id)).collect();
        Ok(PdfImages { doc, ids, infos })
    }

    pub fn images(&self) -> &[ImageInfo] {
        &self.infos
    }

    fn info(&self, id: u32) -> Result<&ImageInfo, String> {
        self.infos.iter().find(|i| i.id == id).ok_or_else(|| format!("image {id} not found"))
    }

    pub fn pixels(&self, id: u32) -> Result<ImagePixels, String> {
        let info = self.info(id)?.clone();
        let Ok(Object::Stream(s)) = self.doc.get_object(self.ids[&id]) else { return Err("not an image".into()) };
        let data = if info.jpeg {
            jpeg_of(s).ok_or("unreadable JPEG stream")?
        } else {
            let mut d = s.decompressed_content().map_err(err)?;
            let need = info.width as usize * info.height as usize * info.comps as usize;
            if d.len() < need {
                return Err("image data is shorter than its size".into());
            }
            d.truncate(need);
            d
        };
        Ok(ImagePixels { width: info.width, height: info.height, comps: info.comps, jpeg: info.jpeg, data })
    }

    /// Replaces the image by `jpeg` (gray or RGB, any size); the page keeps showing it in the same place.
    pub fn replace(&mut self, id: u32, jpeg: &[u8]) -> Result<(), String> {
        if !self.info(id)?.recompressible {
            return Err("this image cannot be replaced safely".into());
        }
        let (w, h, comps) = jpeg_info(jpeg)?;
        let cs = match comps {
            1 => "DeviceGray",
            3 => "DeviceRGB",
            _ => return Err("only gray and RGB JPEGs are supported".into()),
        };
        let Ok(Object::Stream(s)) = self.doc.get_object_mut(self.ids[&id]) else { return Err("not an image".into()) };
        s.dict.remove(b"DecodeParms");
        s.dict.remove(b"Decode");
        s.dict.set("Width", w as i64);
        s.dict.set("Height", h as i64);
        s.dict.set("ColorSpace", cs);
        s.dict.set("BitsPerComponent", 8);
        s.dict.set("Filter", "DCTDecode");
        s.set_content(jpeg.to_vec());
        s.allows_compression = false;
        if let Some(i) = self.infos.iter_mut().find(|i| i.id == id) {
            (i.width, i.height, i.jpeg, i.comps) = (w, h, true, comps as u32);
        }
        Ok(())
    }

    pub fn save(self) -> Result<Vec<u8>, String> {
        save(self.doc)
    }
}

// ------------------------------------------------------------------ outline (bookmarks)

/// One bookmark.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct OutlineEntry {
    pub title: String,
    /// Zero-based page, or -1 when the target is missing or not in this document.
    pub page: i32,
    /// Nesting depth, 0 for top level.
    pub level: u32,
}

const PDFDOC_80: [char; 33] = [
    '\u{2022}', '\u{2020}', '\u{2021}', '\u{2026}', '\u{2014}', '\u{2013}', '\u{0192}', '\u{2044}', '\u{2039}', '\u{203A}', '\u{2212}', '\u{2030}', '\u{201E}', '\u{201C}', '\u{201D}', '\u{2018}', '\u{2019}',
    '\u{201A}', '\u{2122}', '\u{FB01}', '\u{FB02}', '\u{0141}', '\u{0152}', '\u{0160}', '\u{0178}', '\u{017D}', '\u{0131}', '\u{0142}', '\u{0153}', '\u{0161}', '\u{017E}', '\u{FFFD}', '\u{20AC}',
];

/// A PDF text string: UTF-16BE or UTF-8 with a byte order mark, otherwise PDFDocEncoding.
pub(crate) fn text_string(b: &[u8]) -> String {
    if b.starts_with(&[0xFE, 0xFF]) {
        let units: Vec<u16> = b[2..].chunks_exact(2).map(|c| u16::from_be_bytes([c[0], c[1]])).collect();
        return String::from_utf16_lossy(&units);
    }
    if b.starts_with(&[0xEF, 0xBB, 0xBF]) {
        return String::from_utf8_lossy(&b[3..]).into_owned();
    }
    b.iter().map(|&c| if (0x80..=0xA0).contains(&c) { PDFDOC_80[(c - 0x80) as usize] } else { c as char }).collect()
}

fn name_tree_lookup(doc: &Document, node: &Dictionary, key: &[u8], depth: usize) -> Option<Object> {
    if depth > 16 {
        return None;
    }
    if let Ok(Object::Array(names)) = node.get(b"Names").map(|o| deref(doc, o)) {
        for pair in names.chunks(2) {
            if let [Object::String(k, _), v] = pair {
                if k == key {
                    return Some(deref(doc, v).clone());
                }
            }
        }
    }
    if let Ok(Object::Array(kids)) = node.get(b"Kids").map(|o| deref(doc, o)) {
        for k in kids {
            if let Object::Dictionary(d) = deref(doc, k) {
                if let Some(v) = name_tree_lookup(doc, d, key, depth + 1) {
                    return Some(v);
                }
            }
        }
    }
    None
}

/// The destination array behind a named destination (old-style `/Dests` dictionary or the `/Names` tree).
fn named_destination(doc: &Document, catalog: &Dictionary, name: &[u8]) -> Option<Object> {
    if let Ok(Object::Dictionary(d)) = catalog.get(b"Dests").map(|o| deref(doc, o)) {
        if let Ok(v) = d.get(name) {
            return Some(deref(doc, v).clone());
        }
    }
    let names = match catalog.get(b"Names").map(|o| deref(doc, o)) {
        Ok(Object::Dictionary(d)) => d,
        _ => return None,
    };
    match names.get(b"Dests").map(|o| deref(doc, o)) {
        Ok(Object::Dictionary(tree)) => name_tree_lookup(doc, tree, name, 0),
        _ => None,
    }
}

fn dest_page(doc: &Document, catalog: &Dictionary, dest: &Object, pages: &BTreeMap<ObjectId, usize>, depth: usize) -> i32 {
    if depth > 4 {
        return -1;
    }
    match deref(doc, dest) {
        Object::Array(a) => match a.first() {
            Some(Object::Reference(id)) => pages.get(id).map(|&i| i as i32).unwrap_or(-1),
            _ => -1,
        },
        Object::Dictionary(d) => d.get(b"D").map(|o| dest_page(doc, catalog, o, pages, depth + 1)).unwrap_or(-1),
        Object::String(s, _) | Object::Name(s) => named_destination(doc, catalog, s).map(|o| dest_page(doc, catalog, &o, pages, depth + 1)).unwrap_or(-1),
        _ => -1,
    }
}

/// Bookmarks in reading order, flattened with their depth.
pub fn outline(bytes: &[u8]) -> Result<Vec<OutlineEntry>, String> {
    let doc = load(bytes)?;
    let root = doc.trailer.get(b"Root").map_err(err)?.as_reference().map_err(err)?;
    let catalog = doc.get_dictionary(root).map_err(err)?.clone();
    let pages: BTreeMap<ObjectId, usize> = doc.get_pages().values().enumerate().map(|(i, id)| (*id, i)).collect();
    let mut out = Vec::new();
    let Some(first) = catalog.get(b"Outlines").ok().and_then(|o| match deref(&doc, o) {
        Object::Dictionary(d) => d.get(b"First").ok().and_then(|f| f.as_reference().ok()),
        _ => None,
    }) else {
        return Ok(out);
    };
    // Depth-first with an explicit stack of (item, level); `Next` siblings are pushed before children so order is preserved.
    let mut seen = std::collections::BTreeSet::new();
    let mut stack: Vec<(ObjectId, u32)> = vec![(first, 0)];
    while let Some((id, level)) = stack.pop() {
        if !seen.insert(id) || out.len() >= 10_000 || level > 32 {
            continue;
        }
        let Ok(item) = doc.get_dictionary(id) else { continue };
        let title = match item.get(b"Title").map(|o| deref(&doc, o)) {
            Ok(Object::String(s, _)) => text_string(s),
            _ => String::new(),
        };
        let target = item.get(b"Dest").ok().cloned().or_else(|| match item.get(b"A").map(|o| deref(&doc, o)) {
            Ok(Object::Dictionary(a)) if a.get(b"S").ok().and_then(|s| s.as_name().ok()) == Some(b"GoTo") => a.get(b"D").ok().cloned(),
            _ => None,
        });
        let page = target.map(|t| dest_page(&doc, &catalog, &t, &pages, 0)).unwrap_or(-1);
        out.push(OutlineEntry { title: if title.is_empty() { "(untitled)".into() } else { title }, page, level });
        if let Ok(Object::Reference(next)) = item.get(b"Next") {
            stack.push((*next, level));
        }
        if let Ok(Object::Reference(child)) = item.get(b"First") {
            stack.push((*child, level + 1));
        }
    }
    Ok(out)
}
