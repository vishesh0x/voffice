use documents_core::pdf::*;

const RGB: &[u8] = include_bytes!("fixtures/tiny_rgb.jpg");
const GRAY: &[u8] = include_bytes!("fixtures/tiny_gray.jpg");

fn line(text: &str) -> OcrLine {
    OcrLine { text: text.into(), l: 2, t: 2, r: 30, b: 8 }
}

fn doc(pages: usize) -> Vec<u8> {
    let mut s = ScanPdf::new();
    for i in 0..pages {
        s.add_jpeg_page(RGB, i % 2 == 1, &[line(&format!("page {}", i + 1))]).unwrap();
    }
    s.finish().unwrap()
}

#[test]
fn scan_pdf_has_pages_with_the_right_geometry() {
    let mut s = ScanPdf::new();
    s.add_jpeg_page(RGB, false, &[]).unwrap(); // 32x24 picture: 595 wide, aspect kept
    s.add_jpeg_page(GRAY, true, &[]).unwrap(); // centred on A4
    assert_eq!(s.page_count(), 2);
    let bytes = s.finish().unwrap();
    assert!(bytes.starts_with(b"%PDF-"));
    assert_eq!(page_count(&bytes).unwrap(), 2);
    let d = lopdf::Document::load_mem(&bytes).unwrap();
    let pages: Vec<_> = d.get_pages().into_values().collect();
    let mb = |i: usize| -> Vec<f32> { d.get_dictionary(pages[i]).unwrap().get(b"MediaBox").unwrap().as_array().unwrap().iter().map(|o| o.as_float().unwrap()).collect() };
    assert_eq!(mb(0), vec![0.0, 0.0, 595.0, 446.25]);
    assert_eq!(mb(1), vec![0.0, 0.0, 595.0, 842.0]);
}

#[test]
fn rejects_unsupported_images() {
    let mut s = ScanPdf::new();
    assert!(s.add_jpeg_page(b"not a jpeg", false, &[]).is_err());
    assert!(s.add_jpeg_page(&RGB[..8], false, &[]).is_err());
}

#[test]
fn organize_reorders_rotates_duplicates_and_inserts_blanks() {
    let src = doc(4);
    let out = organize(
        &src,
        &[
            PageEdit { src: Some(2), rotation: 90 },
            PageEdit { src: Some(0), rotation: 0 },
            PageEdit { src: Some(0), rotation: 180 }, // a duplicate with its own rotation
            PageEdit { src: None, rotation: 0 },
        ],
    )
    .unwrap();
    assert_eq!(page_count(&out).unwrap(), 4);
    let d = lopdf::Document::load_mem(&out).unwrap();
    let pages: Vec<_> = d.get_pages().into_values().collect();
    let rot = |i: usize| d.get_dictionary(pages[i]).unwrap().get(b"Rotate").ok().and_then(|o| o.as_i64().ok()).unwrap_or(0);
    assert_eq!((rot(0), rot(1), rot(2), rot(3)), (90, 0, 180, 0));
    // The blank page takes the size of the page before it.
    let mb = |i: usize| format!("{:?}", d.get_dictionary(pages[i]).unwrap().get(b"MediaBox").unwrap());
    assert_eq!(mb(3), mb(2));
    assert!(organize(&src, &[PageEdit { src: Some(9), rotation: 0 }]).is_err());
}

#[test]
fn subset_and_rotate_all() {
    let src = doc(3);
    let two = subset(&src, &[2, 0]).unwrap();
    assert_eq!(page_count(&two).unwrap(), 2);
    assert!(two.len() < src.len() + 400);
    let turned = rotate_all(&src, 270).unwrap();
    let d = lopdf::Document::load_mem(&turned).unwrap();
    assert!(d.get_pages().values().all(|id| d.get_dictionary(*id).unwrap().get(b"Rotate").unwrap().as_i64().unwrap() == 270));
    let back = rotate_all(&turned, 90).unwrap();
    let d = lopdf::Document::load_mem(&back).unwrap();
    assert!(d.get_pages().values().all(|id| d.get_dictionary(*id).unwrap().get(b"Rotate").unwrap().as_i64().unwrap() == 0));
}

#[test]
fn merge_joins_documents_in_order() {
    let merged = merge(&[doc(2), doc(3), doc(1)]).unwrap();
    assert_eq!(page_count(&merged).unwrap(), 6);
    // Merging a merged file again (object numbers collide between parts) still works.
    assert_eq!(page_count(&merge(&[merged.clone(), merged]).unwrap()).unwrap(), 12);
    assert!(merge(&[b"nope".to_vec()]).is_err());
}

#[test]
fn text_layer_for_other_scripts_uses_a_tounicode_map() {
    let mut s = ScanPdf::new();
    s.add_jpeg_page(RGB, false, &[line("नमस्ते दुनिया"), line("你好，世界"), line("plain (text) \\ é")]).unwrap();
    let bytes = s.finish().unwrap();
    let text = String::from_utf8_lossy(&bytes);
    assert!(text.contains("/Identity-H") && text.contains("/ToUnicode") && text.contains("beginbfchar"));
    assert!(text.contains("3 Tr"));
}

#[test]
fn encrypted_input_is_reported_not_mangled() {
    assert!(page_count(b"%PDF-1.4\ngarbage").is_err());
}

#[test]
fn watermark_and_page_numbers_keep_the_pages_and_add_text() {
    let src = doc(3);
    let w = watermark(&src, "DRAFT (internal) é").unwrap();
    assert_eq!(page_count(&w).unwrap(), 3);
    let d = lopdf::Document::load_mem(&w).unwrap();
    let id = *d.get_pages().values().next().unwrap();
    let content = d.get_page_content(id).unwrap();
    let text = String::from_utf8_lossy(&content);
    assert!(text.contains("/DocGS gs") && text.contains("DRAFT \\(internal\\) \\351"), "{text}");
    assert!(text.trim_start().starts_with('q') && text.contains("\nQ\n"));
    // Non-Latin text cannot be drawn with Helvetica and becomes '?'.
    let z = watermark(&src, "水印").unwrap();
    assert!(String::from_utf8_lossy(&lopdf::Document::load_mem(&z).unwrap().get_page_content(id).unwrap()).contains("(??)"));
    let n = page_numbers(&w).unwrap();
    assert_eq!(page_count(&n).unwrap(), 3);
    let d = lopdf::Document::load_mem(&n).unwrap();
    let last = *d.get_pages().values().last().unwrap();
    assert!(String::from_utf8_lossy(&d.get_page_content(last).unwrap()).contains("(3 / 3)"));
    assert!(watermark(b"nope", "x").is_err());
}

#[test]
fn annotate_draws_strokes_and_stamps_on_the_chosen_pages() {
    use std::collections::BTreeMap;
    let src = doc(3);
    let mut marks = BTreeMap::new();
    marks.insert(
        1,
        PageMarks {
            strokes: vec![
                Stroke { pts: vec![(0.1, 0.1), (0.5, 0.5), (0.9, 0.2)], argb: 0xFFFF0000, width_pt: 3.0, alpha: 1.0 },
                Stroke { pts: vec![(0.2, 0.8), (0.8, 0.8)], argb: 0xFF00FF00, width_pt: 12.0, alpha: 0.4 },
                Stroke { pts: vec![(0.3, 0.3)], argb: 0xFF000000, width_pt: 1.0, alpha: 1.0 }, // a single point is skipped
            ],
            stamps: vec![Stamp { rgba: [255u8, 0, 0, 128].repeat(4 * 3), width: 4, height: 3, cx: 0.5, cy: 0.5, w: 0.25 }],
        },
    );
    let out = annotate(&src, &marks).unwrap();
    assert_eq!(page_count(&out).unwrap(), 3);
    let d = lopdf::Document::load_mem(&out).unwrap();
    let pages: Vec<_> = d.get_pages().into_values().collect();
    let c = |i: usize| String::from_utf8_lossy(&d.get_page_content(pages[i]).unwrap()).to_string();
    assert!(!c(0).contains(" RG") && !c(2).contains(" RG"), "other pages are untouched");
    let p = c(1);
    assert_eq!(p.matches(" S Q").count(), 2);
    assert!(p.contains("1.0000 0.0000 0.0000 RG 3.00 w") && p.contains("/DocIm0 Do"), "{p}");
    assert_eq!(p.matches("gs").count(), 2, "one graphics state per distinct opacity");
    // Bad stamp data is skipped rather than failing the whole save.
    marks.get_mut(&1).unwrap().stamps[0].rgba.truncate(5);
    assert!(annotate(&src, &marks).is_ok());
    assert_eq!(page_count(&annotate(&src, &BTreeMap::new()).unwrap()).unwrap(), 3);
}

#[test]
fn redaction_replaces_pages_and_leaves_no_trace_of_the_old_content() {
    let mut s = ScanPdf::new();
    s.add_jpeg_page(RGB, false, &[line("TOP-SECRET-ALPHA")]).unwrap();
    s.add_jpeg_page(RGB, true, &[line("KEEP-THIS-BRAVO")]).unwrap();
    let src = s.finish().unwrap();
    assert!(String::from_utf8_lossy(&src).contains("TOP-SECRET-ALPHA"));
    let out = replace_pages_with_jpegs(&src, &[(0, GRAY.to_vec())]).unwrap();
    let text = String::from_utf8_lossy(&out);
    assert!(!text.contains("TOP-SECRET-ALPHA"), "the original text is gone from the file");
    assert!(text.contains("KEEP-THIS-BRAVO"), "other pages are untouched");
    let d = lopdf::Document::load_mem(&out).unwrap();
    let pages: Vec<_> = d.get_pages().into_values().collect();
    let mb: Vec<f32> = d.get_dictionary(pages[0]).unwrap().get(b"MediaBox").unwrap().as_array().unwrap().iter().map(|o| o.as_float().unwrap()).collect();
    assert_eq!(mb, vec![0.0, 0.0, 595.0, 446.25]);
    assert!(replace_pages_with_jpegs(&src, &[(5, GRAY.to_vec())]).is_err());
    assert!(replace_pages_with_jpegs(&src, &[(0, b"junk".to_vec())]).is_err());
}

#[test]
fn protect_and_unlock_round_trip() {
    let src = doc(3);
    let locked = protect(&src, "s3cret").unwrap();
    assert!(String::from_utf8_lossy(&locked).contains("/Encrypt"));
    assert!(!String::from_utf8_lossy(&locked).contains("page 1"), "text is not readable in the file");
    assert_eq!(page_count(&locked).unwrap_err(), "This PDF is password protected");
    assert_eq!(unlock(&locked, "wrong").unwrap_err(), "Incorrect password");
    let open = unlock(&locked, "s3cret").unwrap();
    assert_eq!(page_count(&open).unwrap(), 3);
    assert!(!String::from_utf8_lossy(&open).contains("/Encrypt"));
    assert!(String::from_utf8_lossy(&open).contains("page 1"));
    assert!(protect(&src, "").is_err());
    // Protecting a protected file with a new password needs the old one first: refused here, works after unlock.
    assert!(protect(&locked, "other").is_err());
    assert_eq!(page_count(&unlock(&protect(&open, "other").unwrap(), "other").unwrap()).unwrap(), 3);
}

/// A one-page PDF holding a Flate-compressed RGB image with PNG "Up" prediction, plus a masked image.
fn raw_image_pdf(w: usize, h: usize) -> (Vec<u8>, Vec<u8>) {
    use lopdf::{dictionary, Document, Object, Stream};
    let pixels: Vec<u8> = (0..w * h * 3).map(|i| ((i * 7) % 251) as u8).collect();
    let mut predicted = Vec::new();
    for y in 0..h {
        predicted.push(2u8); // PNG filter "Up"
        for x in 0..w * 3 {
            let above = if y == 0 { 0 } else { pixels[(y - 1) * w * 3 + x] };
            predicted.push(pixels[y * w * 3 + x].wrapping_sub(above));
        }
    }
    let mut doc = Document::with_version("1.5");
    let pages = doc.new_object_id();
    let mut img = Stream::new(
        dictionary! { "Type" => "XObject", "Subtype" => "Image", "Width" => w as i64, "Height" => h as i64, "ColorSpace" => "DeviceRGB", "BitsPerComponent" => 8,
            "DecodeParms" => dictionary! { "Predictor" => 15, "Colors" => 3, "Columns" => w as i64, "BitsPerComponent" => 8 } },
        predicted,
    );
    img.compress().unwrap();
    let img_id = doc.add_object(img);
    let mut masked = Stream::new(dictionary! { "Type" => "XObject", "Subtype" => "Image", "Width" => 2, "Height" => 2, "ColorSpace" => "DeviceGray", "BitsPerComponent" => 8, "SMask" => img_id }, vec![0u8; 4]);
    masked.allows_compression = false;
    let masked_id = doc.add_object(masked);
    let content = doc.add_object(Stream::new(dictionary! {}, b"q 100 0 0 100 10 10 cm /Im0 Do /Im1 Do Q".to_vec()));
    let page = doc.add_object(dictionary! { "Type" => "Page", "Parent" => pages, "MediaBox" => vec![0.into(), 0.into(), 200.into(), 200.into()], "Contents" => content,
        "Resources" => dictionary! { "XObject" => dictionary! { "Im0" => img_id, "Im1" => masked_id } } });
    doc.objects.insert(pages, Object::Dictionary(dictionary! { "Type" => "Pages", "Kids" => vec![Object::Reference(page)], "Count" => 1 }));
    let cat = doc.add_object(dictionary! { "Type" => "Catalog", "Pages" => pages });
    doc.trailer.set("Root", Object::Reference(cat));
    let mut out = Vec::new();
    doc.save_to(&mut out).unwrap();
    (out, pixels)
}

#[test]
fn images_are_listed_read_and_replaced() {
    let (pdf, pixels) = raw_image_pdf(40, 30);
    let mut imgs = PdfImages::open(&pdf).unwrap();
    let list = imgs.images().to_vec();
    assert_eq!(list.len(), 2);
    let raw = list.iter().find(|i| i.width == 40).unwrap();
    assert_eq!((raw.height, raw.jpeg, raw.comps, raw.recompressible), (30, false, 3, true));
    let masked = list.iter().find(|i| i.width == 2).unwrap();
    assert!(!masked.recompressible, "an image with a soft mask is left alone");
    let px = imgs.pixels(raw.id).unwrap();
    assert_eq!(px.data, pixels, "Flate and the PNG predictor are undone exactly");
    assert!(imgs.replace(masked.id, RGB).is_err());
    imgs.replace(raw.id, RGB).unwrap();
    let out = imgs.save().unwrap();
    let again = PdfImages::open(&out).unwrap();
    let swapped = again.images().iter().find(|i| i.jpeg).expect("now a JPEG");
    assert_eq!((swapped.width, swapped.height, swapped.comps), (32, 24, 3));
    assert_eq!(again.pixels(swapped.id).unwrap().data, RGB);
    assert_eq!(page_count(&out).unwrap(), 1);
}

#[test]
fn scanned_pages_expose_their_jpegs() {
    let imgs = PdfImages::open(&doc(2)).unwrap();
    assert_eq!(imgs.images().len(), 2);
    assert!(imgs.images().iter().all(|i| i.jpeg && i.comps == 3 && i.recompressible));
    assert_eq!(imgs.pixels(imgs.images()[0].id).unwrap().data, RGB);
    assert!(imgs.pixels(9999).is_err());
}

#[test]
fn outline_with_nesting_actions_named_destinations_and_unicode() {
    let o = outline(include_bytes!("fixtures/outline.pdf")).unwrap();
    let got: Vec<(&str, i32, u32)> = o.iter().map(|e| (e.title.as_str(), e.page, e.level)).collect();
    assert_eq!(
        got,
        vec![("Chapter 1", 0, 0), ("Section 1.1 é中", 1, 1), ("Via action", 2, 1), ("Named dest", 1, 0), ("Bad target", -1, 0)]
    );
    assert!(outline(&doc(2)).unwrap().is_empty());
    assert!(outline(b"nope").is_err());
}
