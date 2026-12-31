package de.crysxd.pocketknife.feature.settings

import de.crysxd.pocketknife.core.BlockingLoaderState
import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.report.ReportSheetState
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.profiles.library.LibraryKind

/** Render-ready App settings screen (app-settings spec). */
data class AppSettingsState(
    val page: AppSettingsPage,
    /** "Settings" / "Open source licenses" / the component name. */
    val title: String,
    /** Titles of the pages from Main down to [page] (iOS pushes one NavigationStack page per entry). */
    val stackTitles: List<String>,
    /** "Done" (iOS shows it; Android uses back). */
    val closeLabel: String,
    /** The main page's groups (also while a sub page is on top: the main page stays below it in the iOS stack). */
    val groups: List<SettingsGroup>,
    val footer: SettingsFooter,
    /** page == Licenses or License (the list stays below the detail in the iOS stack). */
    val licenses: LicensesPage?,
    /** page == License. */
    val license: LicenseDetail?,
    val exportSheet: ExportSheetState?,
    val deleteDialog: DeleteAllDialogState?,
    /** Export writing: the UI shows a blocking loader. */
    val blockingLoader: BlockingLoaderState?,
    /** The system share sheet is open with the zip; answered with `onShareDismissed`. */
    val share: ShareState?,
    /** "Coming soon", "All custom profiles deleted", failures; the UI auto-dismisses it with `onToastExpired`. */
    val toast: ToastState?,
    /** One-shot: the UI opens this URL in the browser, then calls `onUrlOpened`. */
    val openUrl: String?,
    /** The bug report / feedback sheet while open; its intents live on `AppSettingsViewModel.reportSheet`. */
    val reportSheet: ReportSheetState?,
    /** The "Pocket Knife Pro" card at the top of the main page (AC16); null = not wired (tests). */
    val proRow: de.crysxd.pocketknife.feature.pro.ProRowState? = null,
)

enum class AppSettingsPage { Main, Licenses, License }

data class SettingsGroup(val label: String, val rows: List<SettingsRow>)

enum class SettingsRowId { Appearance, AnimatePreview, BackgroundSlicing, AllowMixedTemperatures, PreviewDetail, SmoothEdges, ImportProfiles, ExportProfiles, DeleteAllProfiles, CrashReporting, Faq, BugReport, Feedback, RateApp, RestorePurchase, ManageSubscription, SwitchToLifetime }

enum class SettingsRowKind { Toggle, Link, ExternalLink, Choice }

data class SettingsRow(
    val id: SettingsRowId,
    val label: String,
    val subtitle: String?,
    /** The board's tile glyph as SVG path data (24 x 24 viewBox, stroke icon), like `SectionSummary.iconPath`. */
    val iconPath: String,
    val kind: SettingsRowKind,
    /** Toggle only. */
    val checked: Boolean,
    val enabled: Boolean,
    /** Delete all profiles: red tile and label. */
    val danger: Boolean,
    /** Choice only: the option labels (iOS menu picker, Android dropdown) and the selected one. */
    val options: List<String> = emptyList(),
    val selectedIndex: Int = -1,
    /** Choice only: the selected option's label, shown at the row's end. */
    val value: String? = null,
    /** Pro badge text after the label (AC5), null = none. */
    val badge: String? = null,
)

data class SettingsFooter(
    /** "Version 1.0.0 was" (the UI bolds the [boldParts]). */
    val versionLine: String,
    /** "made for you with love in Europe". */
    val madeLine: String,
    /** "Using Orca 2.5.0 slicing engine"; null when the engine version is unknown. */
    val engineLine: String?,
    /** Parts of [versionLine] and [madeLine] shown bold (the version, "for you"). */
    val boldParts: List<String>,
    val privacyLabel: String,
    val termsLabel: String,
    val licensesLabel: String,
    /** Shown between the three links ("Data privacy – Terms – Licenses"). */
    val linkSeparator: String,
)

data class LicensesPage(val lead: String, val linkText: String, val rows: List<LicenseRow>)

data class LicenseRow(val id: String, val name: String, val license: String)

/** [text] is cut into paragraphs so the UI can render a 34 KB license lazily. */
data class LicenseDetail(val paragraphs: List<String>, val url: String?, val urlLabel: String)

data class ExportSheetState(
    val title: String,
    val lead: String,
    val cancelLabel: String,
    val rows: List<ExportRow>,
    val footnote: String,
    val exportLabel: String,
    val exportEnabled: Boolean,
)

data class ExportRow(val kind: LibraryKind, val label: String, val subtitle: String, val checked: Boolean)

data class DeleteAllDialogState(
    val title: String,
    val message: String,
    /** iOS phone action sheet: "Delete all profiles". */
    val confirmLabel: String,
    /** Dialog (Android, tablets): "Delete all". */
    val dialogConfirmLabel: String,
    val cancelLabel: String,
)

/** One component of the bundled license list (generated, see `generateLicenses` in shared/build.gradle.kts). */
internal data class LicenseComponent(
    val id: String,
    val name: String,
    /** Display name of the license(s), e.g. "GNU AGPL 3.0". */
    val license: String,
    /** Ids of the license texts (`GeneratedLicenses.texts`). */
    val textIds: List<String>,
    val url: String?,
    /** Engine components are listed first. */
    val engine: Boolean,
    /** The key of its row in the licenses list (hand-kept entries only). */
    val docs: String?,
    val notice: String?,
)
