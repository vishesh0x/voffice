#!/usr/bin/env bash
# Opens every file EditingFeaturesTest saved (app/build/outputs/interop) in LibreOffice headless, converts it to PDF and checks that
# the PDF exists, has at least one page, contains an expected word and shows no formula error (Err:5xx, #NAME? ...). Run the test first:
#   ./gradlew testFossDebugUnitTest --tests '*EditingFeaturesTest*'
#   bash app/src/test/resources/check_interop.sh [interop-dir]
set -u
here="$(cd "$(dirname "$0")" && pwd)"
dir="${1:-$here/../../../build/outputs/interop}"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT

# file -> a word the PDF must contain
expect() {
  case "$1" in
    edited-report.*) echo "Inserted heading" ;;
    report.*) echo "Quarterly" ;;
    new.*) echo "Project memo" ;;
    literal.md) echo "Price" ;;
    edited-launch.pptx|edited-lo-launch.pptx|edited-classic-4x3.pptx|edited-launch.odp) echo "Edited title" ;;
    outline.pptx) echo "Roadmap" ;;
    from-ppt.pptx) echo "Product launch" ;;
    sheet.*) echo "Pens" ;;
    edited-sales.*|edited-lo-sales.*|edited-table.csv) echo "Added row" ;;
    *) echo "" ;;
  esac
}

text_of() {   # PDF -> text
  if command -v pdftotext >/dev/null; then pdftotext -layout "$1" - 2>/dev/null
  else python3 -I -c 'import sys,pypdf; print("\n".join(p.extract_text() or "" for p in pypdf.PdfReader(sys.argv[1]).pages))' "$1"; fi
}
pages_of() {
  if command -v pdfinfo >/dev/null; then pdfinfo "$1" 2>/dev/null | awk '/^Pages:/ {print $2}'
  else python3 -I -c 'import sys,pypdf; print(len(pypdf.PdfReader(sys.argv[1]).pages))' "$1"; fi
}

pass=0; fail=0
shopt -s nullglob
files=("$dir"/*)
[ ${#files[@]} -gt 0 ] || { echo "no files in $dir (run EditingFeaturesTest first)"; exit 2; }
for f in "${files[@]}"; do
  name="$(basename "$f")"; word="$(expect "$name")"
  if [ -z "$word" ]; then echo "FAIL $name: no expected word in the table"; fail=$((fail+1)); continue; fi
  out="$tmp/out-$name"; mkdir -p "$out"
  timeout 180 soffice -env:UserInstallation="file://$tmp/profile" --headless --convert-to pdf --outdir "$out" "$f" >/dev/null 2>&1
  pdf="$out/${name%.*}.pdf"
  if [ ! -s "$pdf" ]; then echo "FAIL $name: no PDF"; fail=$((fail+1)); continue; fi
  n="$(pages_of "$pdf")"
  if [ -z "$n" ] || [ "$n" -lt 1 ]; then echo "FAIL $name: $n pages"; fail=$((fail+1)); continue; fi
  # A formula LibreOffice cannot read or calculate shows as Err:5xx or an error code: the file opened but is not right.
  bad="$(text_of "$pdf" | grep -oE 'Err:[0-9]{3}|#NAME\?|#REF!|#VALUE!|#DIV/0!|#N/A' | sort -u | tr '\n' ' ')"
  if [ -n "$bad" ]; then echo "FAIL $name: LibreOffice shows $bad"; fail=$((fail+1)); continue; fi
  if text_of "$pdf" | tr -s ' \n' ' ' | grep -qF "$word"; then echo "ok   $name: $n page(s), contains \"$word\""; pass=$((pass+1))
  else echo "FAIL $name: $n page(s), \"$word\" not found"; fail=$((fail+1)); fi
done
echo "$pass passed, $fail failed"
[ "$fail" -eq 0 ]
