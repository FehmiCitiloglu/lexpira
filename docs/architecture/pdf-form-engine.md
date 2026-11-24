# AcroForm Engine & Compatibility Policy (Phase 7 / Master Prompt §19)

Date: 2026-11-24

## 1. Supported Interactive PDF Forms (`PdfBoxFormEditor`)

`PdfBoxFormEditor` inspects and fills standard ISO-32000 **AcroForm** (`/AcroForm`) PDFs using `PDFBox-Android 2.0.27.0`:

| Field Kind | Supported Operations | Notes |
|---|---|---|
| Single-line Text (`PDTextField`) | Inspect, fill, max-length aware, required/read-only respected | Unicode-safe values saved with refreshed appearances |
| Multiline Text (`PDTextField.isMultiline`) | Inspect, multiline fill | Preserves line breaks |
| Checkbox (`PDCheckBox`) | Toggle checked/unchecked (`check()` / `unCheck()`) | Reads export value (`onValue`) accurately |
| Radio Group (`PDRadioButton`) | Select option from `onValues`; single grouped `PdfFormFieldWidget` with union rect | Avoids duplicate widget rows in inspector UI |
| Choice Dropdown / List (`PDComboBox`, `PDListBox`) | Single & multi-selection from `optionsDisplayValues` / `options` | Saved cleanly into `/V` |
| Signature Field (`PDSignatureField`) | Detected & reported read-only | Never overwritten; triggers signature invalidation warning if document is modified |
| Pushbutton (`PDPushButton`) | Detected & ignored safely | Button JavaScript actions are **never** executed |

## 2. Appearance Refresh & Non-Destructive Flattening Policy

- **Default Save (`flatten = false`):** Calls `acroForm.refreshAppearances()` (with `needAppearances = true` fallback if a field lacks custom appearance font resources) so filled values remain **editable AcroForm fields** that display consistently in Adobe Acrobat, Foxit, Chrome, and macOS Preview.
- **Explicit Opt-in Flattening (`flatten = true`):** Only runs when the user explicitly toggles "Flatten forms on export" in the UI. Calls `acroForm.flatten()`, baking appearance streams permanently into page content and removing interactive widgets.
- **Read-Only & Required Field Enforcement:** Updates targeting read-only fields are refused and listed in `PdfFormSaveReport.skippedReadOnlyFields`. Empty required fields are reported in `missingRequiredFields` without silently corrupting field flags.

## 3. XFA & Embedded PDF JavaScript Security Policy

- **XFA Dynamic Forms (`acroForm.hasXFA()`):** Classified immediately as `FormCompatibilityStatus.XFA_UNSUPPORTED`. All fields are forced read-only and a prominent banner explains that dynamic XML Forms Architecture (XFA) is unsupported.
- **Embedded PDF JavaScript:** `PdfBoxSignatureInspector.detectEmbeddedJavaScript(doc)` scans document `/OpenAction`, `/Names/JavaScript`, `/AA` additional actions, and form/annotation action dictionaries. When detected, compatibility is reported as `FormCompatibilityStatus.ACROFORM_WITH_JS_IGNORED` with an explicit warning. **Lexpira NEVER executes embedded PDF JavaScript** (closing a major PDF attack vector while keeping standard field filling safe).
