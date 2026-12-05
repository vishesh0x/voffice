//! Core of the Documents app, in pure Rust.
//!
//! The first module is a port of the Kotlin spreadsheet engine (`Xlsx.kt`): cell references, the formula
//! parser/evaluator, number formatting and row/column editing. Behaviour matches the Kotlin version, including
//! its quirks, so both can be run against the same test cases (see `tests/engine.rs`); intentional differences
//! are listed in `README.md`.

pub mod csv;
pub mod imaging;
pub mod numfmt;
pub mod ods;
pub mod pdf;
pub mod pdf_edit;
pub mod pdf_forms;
pub mod pdf_text;
pub mod refs;
pub mod sheet;
pub mod value;
pub mod xlsx;

mod funcs;
mod parser;
mod xml;

pub use refs::{col_index, col_name, parse_ref, ref_name};
pub use sheet::{AutoFilter, CellFmt, ChartData, ChartSpec, CondRule, Sheet, Validation};
pub use value::Value;
