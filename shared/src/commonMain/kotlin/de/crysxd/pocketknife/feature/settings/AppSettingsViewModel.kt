package de.crysxd.pocketknife.feature.settings

import de.crysxd.pocketknife.canvas.CanvasOptions
import de.crysxd.pocketknife.core.Appearance
import de.crysxd.pocketknife.core.AppearanceSetting
import de.crysxd.pocketknife.core.BlockingLoaderState
import de.crysxd.pocketknife.core.PreviewLayers
import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.feature.editor.ShareState
import de.crysxd.pocketknife.feature.profileimport.ProfileImportEntry
import de.crysxd.pocketknife.feature.report.ReportKind
import de.crysxd.pocketknife.feature.report.ReportSheetState
import de.crysxd.pocketknife.feature.report.ReportSheetViewModel
import de.crysxd.pocketknife.feature.project.ToastState
import de.crysxd.pocketknife.profiles.export.ExportCounts
import de.crysxd.pocketknife.profiles.export.ProfileExporter
import de.crysxd.pocketknife.profiles.library.LibraryKind
import de.crysxd.pocketknife.profiles.store.FilamentRepository
import de.crysxd.pocketknife.profiles.store.PrintProfileRepository
import de.crysxd.pocketknife.profiles.store.PrinterRepository
import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * App settings: the three persisted switches, profile import / export / delete, the Help rows, the footer and the
 * license pages. Created per open by the app graph and closed when the screen closes; [onClose] leaves the screen (navigation).
 */
class AppSettingsViewModel(
    private val preferences: Preferences,
    private val printers: PrinterRepository,
    private val filaments: FilamentRepository,
    private val prints: PrintProfileRepository,
    private val exporter: ProfileExporter,
    /** Import profiles row (AC9a): the profile import help screen. */
    private val profileImport: ProfileImportEntry,
    /** `SlicingEngine.version`; blank or "unknown" hides the engine line. */
    private val engineVersion: () -> String,
    private val appVersion: String,
    /** Cache folder the zip is written into. */
    private val exportDir: String,
    /** Creates the report sheet view model; its argument closes the sheet (bug-reports.md). */
    private val reportSheetFactory: (kind: ReportKind, onClose: () -> Unit) -> ReportSheetViewModel,
    private val onClose: () -> Unit,
    /** AC5 / AC8: the Import profiles row is Pro; null = not gated (tests). */
    private val pro: de.crysxd.pocketknife.feature.pro.ProAccess? = null,
    /** AC16 / AC14: the Pro row and the restore row open the paywall; null = not wired (tests). */
    private val paywall: de.crysxd.pocketknife.feature.pro.PaywallEntry? = null,
    private val dateFormatter: de.crysxd.pocketknife.core.DateFormatter? = null,
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val storeKind: de.crysxd.pocketknife.feature.pro.StoreKind = de.crysxd.pocketknife.feature.pro.platformStoreKind(),
    /** Dark mode: the owner of the Theme choice (the app root applies it). */
    private val appearance: AppearanceSetting = AppearanceSetting(preferences),
) : ViewModel() {

    private data class Internal(
        val page: AppSettingsPage = AppSettingsPage.Main,
        val licenseId: String? = null,
        val animatePreview: Boolean,
        val backgroundSlicing: Boolean,
        val allowMixedTemperatures: Boolean,
        val crashReporting: Boolean,
        val previewLayers: PreviewLayers,
        val smoothEdges: Boolean,
        val appearance: Appearance,
        val counts: ExportCounts = ExportCounts(printers = 0, filaments = 0, prints = 0),
        /** Every stored profile (what Delete all removes). */
        val stored: ExportCounts = ExportCounts(printers = 0, filaments = 0, prints = 0),
        val exportKinds: Set<LibraryKind>? = null,
        val deleteOpen: Boolean = false,
        val busy: Boolean = false,
        /** What the blocking loader says while [busy]. */
        val loader: BlockingLoaderState? = null,
        val share: ShareState? = null,
        val toast: ToastState? = null,
        val openUrl: String? = null,
        val reportSheet: ReportSheetState? = null,
    )

    private var internal = Internal(
        animatePreview = preferences.animatePreview,
        backgroundSlicing = preferences.backgroundSlicing,
        allowMixedTemperatures = preferences.allowMixedTemperatures,
        crashReporting = preferences.crashReporting,
        previewLayers = preferences.previewLayers,
        smoothEdges = preferences.smoothEdges,
        appearance = appearance.appearance.value,
    )
    private val mutableState = MutableStateFlow(render(internal))
    val state: StateFlow<AppSettingsState> = mutableState

    private var toastCounter = 0

    private var report: ReportSheetViewModel? = null
    private var reportJob: Job? = null

    /** Intents of the open report sheet (null while closed); the UIs forward the sheet's events here. */
    val reportSheet: ReportSheetViewModel? get() = report

    init {
        pro?.let { access -> scope.launch { access.state.collect { update { it } } } }
        scope.launch {
            printers.load()
            filaments.load()
            prints.load()
            // Counts follow the repositories (a profile import from this screen adds some).
            combine(printers.profiles, filaments.profiles, prints.profiles) { p, f, r -> ExportCounts(p.size, f.size, r.size) }.collect { stored ->
                val exportable = exporter.counts().getOrNull() ?: ExportCounts(printers = 0, filaments = 0, prints = 0)
                update { it.copy(stored = stored, counts = exportable) }
            }
        }
    }

    // ---- Navigation ----------------------------------------------------------------------------

    /** Done (iOS), scrim tap (tablet): closes settings from any page. */
    fun onCloseClicked() {
        Napier.i(tag = TAG, message = "onCloseClicked")
        onClose()
    }

    /** Back arrow / system back / the iOS chevron on a sub page: one page up; on the main page it closes. */
    fun onBackClicked() {
        Napier.i(tag = TAG, message = "onBackClicked (${internal.page})")
        when {
            internal.reportSheet != null -> report?.onCancelClicked()
            internal.exportKinds != null -> onExportDismissed()
            internal.deleteOpen -> onDeleteAllCancelled()
            internal.page == AppSettingsPage.License -> update { it.copy(page = AppSettingsPage.Licenses, licenseId = null) }
            internal.page == AppSettingsPage.Licenses -> update { it.copy(page = AppSettingsPage.Main) }
            else -> onClose()
        }
    }

    // ---- Appearance ----------------------------------------------------------------------------

    /** Dark mode AC1, AC3: [index] into `Strings.AppSettings.THEME_OPTIONS` (= `Appearance` order). */
    fun onAppearanceSelected(index: Int) {
        val choice = Appearance.entries.getOrNull(index) ?: return
        Napier.i(tag = TAG, message = "onAppearanceSelected($choice)")
        appearance.select(choice)
        update { it.copy(appearance = choice) }
    }

    // ---- Slicing, privacy ----------------------------------------------------------------------

    fun onAnimatePreviewToggled(on: Boolean) {
        Napier.i(tag = TAG, message = "onAnimatePreviewToggled($on)")
        preferences.animatePreview = on
        update { it.copy(animatePreview = on) }
    }

    /** Preview performance AC1: [index] into `Strings.AppSettings.PREVIEW_DETAIL_OPTIONS` (= `PreviewLayers` order). */
    fun onPreviewDetailSelected(index: Int) {
        val choice = PreviewLayers.entries.getOrNull(index) ?: return
        Napier.i(tag = TAG, message = "onPreviewDetailSelected($choice)")
        preferences.previewLayers = choice
        update { it.copy(previewLayers = choice) }
    }

    fun onBackgroundSlicingToggled(on: Boolean) {
        Napier.i(tag = TAG, message = "onBackgroundSlicingToggled($on)")
        preferences.backgroundSlicing = on
        update { it.copy(backgroundSlicing = on) }
    }

    /** Multi-color AC21: slice plates whose filament temperatures do not overlap (app-wide, off by default). */
    fun onAllowMixedTemperaturesToggled(on: Boolean) {
        Napier.i(tag = TAG, message = "onAllowMixedTemperaturesToggled($on)")
        preferences.allowMixedTemperatures = on
        update { it.copy(allowMixedTemperatures = on) }
    }

    /** Applies the next time a project opens (a new canvas WebView reads [CanvasOptions]). */
    fun onSmoothEdgesToggled(on: Boolean) {
        Napier.i(tag = TAG, message = "onSmoothEdgesToggled($on)")
        preferences.smoothEdges = on
        CanvasOptions.smoothEdges = on
        update { it.copy(smoothEdges = on) }
    }

    fun onCrashReportingToggled(on: Boolean) {
        Napier.i(tag = TAG, message = "onCrashReportingToggled($on)")
        preferences.crashReporting = on
        update { it.copy(crashReporting = on) }
    }

    // ---- Profiles ------------------------------------------------------------------------------

    fun onImportProfilesClicked() {
        Napier.i(tag = TAG, message = "onImportProfilesClicked")
        // Profile import is free.
        profileImport.onHowToExport()
    }

    /** AC16: the Pro card. Free / Trial open the paywall, a subscription opens the store's management, other Pro does nothing. */
    fun onProRowClicked() {
        Napier.i(tag = TAG, message = "onProRowClicked")
        when (proRow()?.action) {
            de.crysxd.pocketknife.feature.pro.ProRowAction.Paywall -> paywall?.onOpenFromSettings()
            de.crysxd.pocketknife.feature.pro.ProRowAction.ManageSubscription -> openManageSubscription()
            else -> Unit
        }
    }

    /** "Already bought Pro on this account?" (AC14): the paywall sheet checks the store. */
    fun onRestoreClicked() {
        Napier.i(tag = TAG, message = "onRestoreClicked")
        paywall?.onRestoreFromSettings()
    }

    /** "Manage subscription": the store's page (one-shot [AppSettingsState.openUrl]). */
    fun onManageSubscriptionClicked() {
        Napier.i(tag = TAG, message = "onManageSubscriptionClicked")
        openManageSubscription()
    }

    /** AC26: "Switch to lifetime" of a subscriber: the paywall with the one lifetime plan. */
    fun onSwitchToLifetimeClicked() {
        Napier.i(tag = TAG, message = "onSwitchToLifetimeClicked")
        paywall?.onSwitchToLifetime()
    }

    private fun openManageSubscription() {
        val url = if (storeKind == de.crysxd.pocketknife.feature.pro.StoreKind.AppStore) Strings.Pro.MANAGE_URL_APPLE else Strings.Pro.MANAGE_URL_GOOGLE
        update { it.copy(openUrl = url) }
    }

    private fun proRow(): de.crysxd.pocketknife.feature.pro.ProRowState? {
        val state = pro?.state?.value ?: return null
        val formatter = dateFormatter ?: return null
        return de.crysxd.pocketknife.feature.pro.ProRow.of(state = state, now = clock(), dateFormatter = formatter)
    }

    /** Opens the export sheet with every row that has profiles ticked. */
    fun onExportClicked() {
        Napier.i(tag = TAG, message = "onExportClicked")
        val counts = internal.counts
        if (counts.total == 0 || internal.busy) return
        update { it.copy(exportKinds = EXPORT_KINDS.filter { kind -> counts.of(kind) > 0 }.toSet()) }
    }

    fun onExportRowToggled(kind: LibraryKind) {
        Napier.i(tag = TAG, message = "onExportRowToggled($kind)")
        val kinds = internal.exportKinds ?: return
        if (internal.counts.of(kind) == 0) return
        update { it.copy(exportKinds = if (kind in kinds) kinds - kind else kinds + kind) }
    }

    fun onExportDismissed() {
        Napier.i(tag = TAG, message = "onExportDismissed")
        if (internal.busy) return
        update { it.copy(exportKinds = null) }
    }

    fun onExportConfirmed() {
        val kinds = internal.exportKinds?.takeIf { it.isNotEmpty() } ?: return
        if (internal.busy) return
        Napier.i(tag = TAG, message = "onExportConfirmed (${kinds.size} kinds)")
        update { it.copy(busy = true, loader = BlockingLoaderState(title = Strings.Loader.EXPORTING_PROFILES, subtitle = Strings.Loader.PACKING_PROFILES)) }
        scope.launch {
            exporter.export(kinds = kinds, dir = exportDir, fileName = Strings.AppSettings.EXPORT_FILE_NAME).fold(
                onSuccess = { path ->
                    Napier.i(tag = TAG, message = "Profiles exported")
                    update {
                        it.copy(
                            busy = false,
                            exportKinds = null,
                            share = ShareState(path = path, fileName = Strings.AppSettings.EXPORT_FILE_NAME, mimeType = "application/zip"),
                        )
                    }
                },
                onFailure = { e ->
                    Napier.w(tag = TAG, message = "Profile export failed", throwable = e)
                    update { it.copy(busy = false, exportKinds = null, toast = toast(Strings.AppSettings.EXPORT_FAILED)) }
                },
            )
        }
    }

    fun onShareDismissed() {
        Napier.i(tag = TAG, message = "onShareDismissed")
        update { it.copy(share = null) }
    }

    fun onDeleteAllClicked() {
        Napier.i(tag = TAG, message = "onDeleteAllClicked")
        if (internal.stored.total == 0 || internal.busy) return
        update { it.copy(deleteOpen = true) }
    }

    fun onDeleteAllCancelled() {
        Napier.i(tag = TAG, message = "onDeleteAllCancelled")
        update { it.copy(deleteOpen = false) }
    }

    /** Removes every printer, filament and print profile (repositories one by one, no rollback) and clears the active / last used ids. */
    fun onDeleteAllConfirmed() {
        if (!internal.deleteOpen || internal.busy) return
        Napier.i(tag = TAG, message = "onDeleteAllConfirmed (${internal.stored.total} profiles)")
        update { it.copy(deleteOpen = false, busy = true, loader = BlockingLoaderState(title = Strings.Loader.DELETING_PROFILES, subtitle = null)) }
        scope.launch {
            // Prints and filaments first: the printer repository's own removal re-picks the active printer, deleting printers last ends with none.
            val result = runCatching {
                prints.deleteAll().getOrThrow()
                filaments.deleteAll().getOrThrow()
                printers.deleteAll().getOrThrow()
            }
            result.onFailure { Napier.w(tag = TAG, message = "Delete all profiles failed", throwable = it) }
            update {
                it.copy(
                    busy = false,
                    toast = toast(if (result.isSuccess) Strings.AppSettings.DELETE_DONE else Strings.AppSettings.DELETE_FAILED),
                )
            }
        }
    }

    // ---- Help ----------------------------------------------------------------------------------

    fun onFaqClicked() {
        Napier.i(tag = TAG, message = "onFaqClicked")
        update { it.copy(toast = toast(Strings.AppSettings.COMING_SOON)) }
    }

    fun onBugReportClicked() {
        Napier.i(tag = TAG, message = "onBugReportClicked")
        openReport(ReportKind.Bug)
    }

    fun onFeedbackClicked() {
        Napier.i(tag = TAG, message = "onFeedbackClicked")
        openReport(ReportKind.Feedback)
    }

    /** Store review AC11: the store's review page (one-shot [AppSettingsState.openUrl]); the prompt counters stay as they are. */
    fun onRateAppClicked() {
        Napier.i(tag = TAG, message = "onRateAppClicked")
        update { it.copy(openUrl = Strings.AppSettings.rateUrl) }
    }

    private fun openReport(kind: ReportKind) {
        if (report != null) return
        val sheet = reportSheetFactory(kind) { closeReport() }
        report = sheet
        reportJob = scope.launch { sheet.state.collect { s -> update { it.copy(reportSheet = s) } } }
    }

    private fun closeReport() {
        reportJob?.cancel()
        report?.close()
        report = null
        update { it.copy(reportSheet = null) }
    }

    // ---- Licenses ------------------------------------------------------------------------------

    fun onLicensesClicked() {
        Napier.i(tag = TAG, message = "onLicensesClicked")
        update { it.copy(page = AppSettingsPage.Licenses) }
    }

    /** Footer "Data privacy": the hosted policy in the external browser (AC13). */
    fun onPrivacyClicked() {
        Napier.i(tag = TAG, message = "onPrivacyClicked")
        update { it.copy(openUrl = Strings.AppSettings.PRIVACY_URL) }
    }

    /** Footer "Terms": the hosted terms in the external browser (AC13). */
    fun onTermsClicked() {
        Napier.i(tag = TAG, message = "onTermsClicked")
        update { it.copy(openUrl = Strings.AppSettings.TERMS_URL) }
    }

    fun onLicenseClicked(id: String) {
        Napier.i(tag = TAG, message = "onLicenseClicked($id)")
        if (LicenseCatalog.find(id) == null) return
        update { it.copy(page = AppSettingsPage.License, licenseId = id) }
    }

    /** The "GitLab" link of the licenses lead (AGPL §13). */
    fun onSourceLinkClicked() {
        Napier.i(tag = TAG, message = "onSourceLinkClicked")
        update { it.copy(openUrl = Strings.AppSettings.SOURCE_URL) }
    }

    /** The project link of a license detail page. */
    fun onLicenseUrlClicked() {
        Napier.i(tag = TAG, message = "onLicenseUrlClicked")
        val url = internal.licenseId?.let { LicenseCatalog.find(it)?.url } ?: return
        update { it.copy(openUrl = url) }
    }

    fun onUrlOpened() {
        Napier.i(tag = TAG, message = "onUrlOpened")
        update { it.copy(openUrl = null) }
    }

    fun onToastExpired() {
        Napier.i(tag = TAG, message = "onToastExpired")
        update { it.copy(toast = null) }
    }

    override fun close() {
        report?.close()
        report = null
        super.close()
    }

    // ---- Internals -----------------------------------------------------------------------------

    private fun toast(message: String) = ToastState(message = message, actionLabel = null, id = ++toastCounter)

    private fun update(block: (Internal) -> Internal) {
        internal = block(internal)
        mutableState.value = render(internal)
    }

    private fun render(s: Internal): AppSettingsState {
        val component = s.licenseId?.let { LicenseCatalog.find(it) }
        // The engine reports "OrcaSlicer 2.5.0"; the footer line says "Orca" itself.
        val engine = engineVersion().removePrefix("OrcaSlicer").trim().takeIf { it.isNotEmpty() && it != "unknown" }
        return AppSettingsState(
            page = s.page,
            title = when (s.page) {
                AppSettingsPage.Main -> Strings.AppSettings.TITLE
                AppSettingsPage.Licenses -> Strings.AppSettings.LICENSES_TITLE
                AppSettingsPage.License -> component?.name ?: Strings.AppSettings.LICENSES_TITLE
            },
            stackTitles = listOfNotNull(
                Strings.AppSettings.TITLE,
                Strings.AppSettings.LICENSES_TITLE.takeIf { s.page != AppSettingsPage.Main },
                (component?.name ?: Strings.AppSettings.LICENSES_TITLE).takeIf { s.page == AppSettingsPage.License },
            ),
            closeLabel = Strings.AppSettings.DONE,
            groups = groups(s),
            footer = SettingsFooter(
                versionLine = Strings.AppSettings.versionLine(appVersion),
                madeLine = Strings.AppSettings.MADE_LINE,
                engineLine = engine?.let { Strings.AppSettings.engineLine(it) },
                boldParts = listOf(appVersion, Strings.AppSettings.MADE_BOLD),
                privacyLabel = Strings.AppSettings.PRIVACY,
                termsLabel = Strings.AppSettings.TERMS,
                licensesLabel = Strings.AppSettings.LICENSES,
                linkSeparator = Strings.AppSettings.LINK_SEPARATOR,
            ),
            licenses = if (s.page != AppSettingsPage.Main) {
                LicensesPage(
                    lead = Strings.AppSettings.LICENSES_LEAD,
                    linkText = Strings.AppSettings.LICENSES_LINK,
                    rows = LicenseCatalog.components.map { LicenseRow(id = it.id, name = it.name, license = it.license) },
                )
            } else {
                null
            },
            license = if (s.page == AppSettingsPage.License && component != null) {
                LicenseDetail(paragraphs = LicenseCatalog.paragraphs(component), url = component.url, urlLabel = Strings.AppSettings.LICENSE_URL_LABEL)
            } else {
                null
            },
            exportSheet = s.exportKinds?.let { exportSheet(s, it) },
            deleteDialog = if (s.deleteOpen) {
                DeleteAllDialogState(
                    title = Strings.AppSettings.DELETE_TITLE,
                    message = Strings.AppSettings.deleteMessage(printers = s.stored.printers, filaments = s.stored.filaments, prints = s.stored.prints),
                    confirmLabel = Strings.AppSettings.DELETE_CONFIRM_SHEET,
                    dialogConfirmLabel = Strings.AppSettings.DELETE_CONFIRM_DIALOG,
                    cancelLabel = Strings.CANCEL,
                )
            } else {
                null
            },
            blockingLoader = if (s.busy) s.loader else null,
            share = s.share,
            toast = s.toast,
            openUrl = s.openUrl,
            reportSheet = s.reportSheet,
            proRow = proRow(),
        )
    }

    private fun purchasesGroup(): SettingsGroup? {
        val state = pro?.state?.value ?: return null
        if (paywall == null) return null
        val rows = when {
            state.tier != de.crysxd.pocketknife.feature.pro.ProTier.Pro -> listOf(
                link(SettingsRowId.RestorePurchase, Strings.Pro.RESTORE_ROW, Strings.Pro.RESTORE_ROW_SUB, ICON_RESTORE),
            )
            state.plan == de.crysxd.pocketknife.feature.pro.ProPlan.Monthly || state.plan == de.crysxd.pocketknife.feature.pro.ProPlan.Yearly -> listOf(
                manageRow(),
                // AC26: a subscriber can pay once instead.
                link(SettingsRowId.SwitchToLifetime, Strings.Pro.SWITCH_ROW, Strings.Pro.SWITCH_ROW_SUB, ICON_SWITCH),
            )
            // AC26: lifetime bought while the old subscription still renews: the way to cancel it stays here.
            state.subscriptionRenews -> listOf(manageRow())
            else -> return null
        }
        return SettingsGroup(label = Strings.Pro.GROUP_PURCHASES, rows = rows)
    }

    private fun manageRow() = SettingsRow(
        id = SettingsRowId.ManageSubscription,
        label = Strings.Pro.MANAGE_ROW,
        subtitle = Strings.Pro.manageRowSub(storeKind.displayName),
        iconPath = ICON_MANAGE,
        kind = SettingsRowKind.ExternalLink,
        checked = false,
        enabled = true,
        danger = false,
    )

    private fun groups(s: Internal): List<SettingsGroup> = baseGroups(s).let { base ->
        val purchases = purchasesGroup() ?: return@let base
        // Between Privacy and Help.
        base.take(base.lastIndex) + purchases + base.last()
    }

    private fun baseGroups(s: Internal): List<SettingsGroup> = listOf(
        SettingsGroup(
            label = Strings.AppSettings.GROUP_APPEARANCE,
            rows = listOf(
                SettingsRow(
                    id = SettingsRowId.Appearance,
                    label = Strings.AppSettings.THEME,
                    subtitle = Strings.AppSettings.THEME_SUB,
                    iconPath = ICON_APPEARANCE,
                    kind = SettingsRowKind.Choice,
                    checked = false,
                    enabled = true,
                    danger = false,
                    options = Strings.AppSettings.THEME_OPTIONS,
                    selectedIndex = s.appearance.ordinal,
                    value = Strings.AppSettings.THEME_OPTIONS[s.appearance.ordinal],
                ),
            ),
        ),
        SettingsGroup(
            label = Strings.AppSettings.GROUP_SLICING,
            rows = listOf(
                toggle(SettingsRowId.AnimatePreview, Strings.AppSettings.ANIMATE_PREVIEW, Strings.AppSettings.ANIMATE_PREVIEW_SUB, ICON_LAYERS, s.animatePreview),
                toggle(SettingsRowId.BackgroundSlicing, Strings.AppSettings.BACKGROUND_SLICING, Strings.AppSettings.BACKGROUND_SLICING_SUB, ICON_CLOCK, s.backgroundSlicing),
                toggle(SettingsRowId.AllowMixedTemperatures, Strings.AppSettings.MIXED_TEMPS, Strings.AppSettings.MIXED_TEMPS_SUB, ICON_THERMOMETER, s.allowMixedTemperatures),
            ),
        ),
        SettingsGroup(
            label = Strings.AppSettings.GROUP_PREVIEW,
            rows = listOf(
                SettingsRow(
                    id = SettingsRowId.PreviewDetail,
                    label = Strings.AppSettings.PREVIEW_DETAIL,
                    subtitle = Strings.AppSettings.PREVIEW_DETAIL_SUB,
                    iconPath = ICON_GAUGE,
                    kind = SettingsRowKind.Choice,
                    checked = false,
                    enabled = true,
                    danger = false,
                    options = Strings.AppSettings.PREVIEW_DETAIL_OPTIONS,
                    selectedIndex = s.previewLayers.ordinal,
                    value = Strings.AppSettings.PREVIEW_DETAIL_OPTIONS[s.previewLayers.ordinal],
                ),
                toggle(SettingsRowId.SmoothEdges, Strings.AppSettings.SMOOTH_EDGES, Strings.AppSettings.SMOOTH_EDGES_SUB, ICON_SPARKLE, s.smoothEdges),
            ),
        ),
        SettingsGroup(
            label = Strings.AppSettings.GROUP_PROFILES,
            rows = listOf(
                link(SettingsRowId.ImportProfiles, Strings.AppSettings.IMPORT_PROFILES, Strings.AppSettings.IMPORT_PROFILES_SUB, ICON_IMPORT),
                link(SettingsRowId.ExportProfiles, Strings.AppSettings.EXPORT_PROFILES, Strings.AppSettings.EXPORT_PROFILES_SUB, ICON_EXPORT, enabled = s.counts.total > 0),
                link(
                    SettingsRowId.DeleteAllProfiles,
                    Strings.AppSettings.DELETE_ALL_PROFILES,
                    Strings.AppSettings.DELETE_ALL_PROFILES_SUB,
                    ICON_TRASH,
                    enabled = s.stored.total > 0,
                    danger = true,
                ),
            ),
        ),
        SettingsGroup(
            label = Strings.AppSettings.GROUP_PRIVACY,
            rows = listOf(toggle(SettingsRowId.CrashReporting, Strings.AppSettings.CRASH_REPORTING, Strings.AppSettings.CRASH_REPORTING_SUB, ICON_SHIELD, s.crashReporting)),
        ),
        SettingsGroup(
            label = Strings.AppSettings.GROUP_HELP,
            rows = listOf(
                SettingsRow(
                    id = SettingsRowId.Faq, label = Strings.AppSettings.FAQ, subtitle = null, iconPath = ICON_HELP, kind = SettingsRowKind.ExternalLink,
                    checked = false, enabled = true, danger = false,
                ),
                link(SettingsRowId.BugReport, Strings.AppSettings.BUG_REPORT, Strings.AppSettings.BUG_REPORT_SUB, ICON_BUG),
                link(SettingsRowId.Feedback, Strings.AppSettings.FEEDBACK, Strings.AppSettings.FEEDBACK_SUB, ICON_FEEDBACK),
                SettingsRow(
                    id = SettingsRowId.RateApp, label = Strings.AppSettings.RATE, subtitle = Strings.AppSettings.rateSubtitle, iconPath = ICON_RATE,
                    kind = SettingsRowKind.ExternalLink, checked = false, enabled = true, danger = false,
                ),
            ),
        ),
    )

    private fun toggle(id: SettingsRowId, label: String, subtitle: String, icon: String, checked: Boolean) = SettingsRow(
        id = id, label = label, subtitle = subtitle, iconPath = icon, kind = SettingsRowKind.Toggle, checked = checked, enabled = true, danger = false,
    )

    private fun link(id: SettingsRowId, label: String, subtitle: String, icon: String, enabled: Boolean = true, danger: Boolean = false, badge: String? = null) = SettingsRow(
        id = id, label = label, subtitle = subtitle, iconPath = icon, kind = SettingsRowKind.Link, checked = false, enabled = enabled, danger = danger, badge = badge,
    )

    private fun exportSheet(s: Internal, kinds: Set<LibraryKind>): ExportSheetState {
        val rows = EXPORT_KINDS.filter { s.counts.of(it) > 0 }.map { kind ->
            val count = s.counts.of(kind)
            ExportRow(
                kind = kind,
                label = when (kind) {
                    LibraryKind.Machine -> Strings.AppSettings.EXPORT_PRINTERS
                    LibraryKind.Filament -> Strings.AppSettings.EXPORT_FILAMENTS
                    else -> Strings.AppSettings.EXPORT_PRINTS
                },
                subtitle = when (kind) {
                    LibraryKind.Machine -> Strings.AppSettings.exportPrinters(count)
                    LibraryKind.Filament -> Strings.AppSettings.exportFilaments(count)
                    else -> Strings.AppSettings.exportPrints(count)
                },
                checked = kind in kinds,
            )
        }
        return ExportSheetState(
            title = Strings.AppSettings.EXPORT_TITLE,
            lead = Strings.AppSettings.EXPORT_LEAD,
            cancelLabel = Strings.CANCEL,
            rows = rows,
            footnote = Strings.AppSettings.EXPORT_FOOTNOTE,
            exportLabel = Strings.AppSettings.EXPORT_BUTTON,
            exportEnabled = rows.any { it.checked },
        )
    }

    private companion object {
        const val TAG = "AppSettingsViewModel"
        val EXPORT_KINDS = listOf(LibraryKind.Machine, LibraryKind.Filament, LibraryKind.Process)

        // Tile glyphs, 24 x 24 stroke paths.
        const val ICON_LAYERS = "M12 3 3 8l9 5 9-5-9-5ZM3 13l9 5 9-5"
        const val ICON_GAUGE = "M4 18a8 8 0 1 1 16 0M12 18l4-6"
        /** Half-filled circle: light and dark. */
        const val ICON_APPEARANCE = "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18zM12 3v18M12 7.5h5.5M12 12h9M12 16.5h5.5"
        const val ICON_SPARKLE = "M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM19 16l.8 2.2L22 19l-2.2.8L19 22l-.8-2.2L16 19l2.2-.8z"
        const val ICON_THERMOMETER = "M10 14.5V5a2 2 0 1 1 4 0v9.5a4 4 0 1 1-4 0ZM12 9v7"
        const val ICON_CLOCK = "M12 7v5l3 2M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z"
        const val ICON_IMPORT = "M12 15V4M7.5 8.5 12 4l4.5 4.5M5 19h14"
        const val ICON_EXPORT = "M12 4v11M7.5 10.5 12 15l4.5-4.5M5 19h14"
        const val ICON_TRASH = "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"
        const val ICON_SHIELD = "M12 3 4 6v6c0 4.5 3.4 8.2 8 9 4.6-.8 8-4.5 8-9V6z"
        const val ICON_HELP = "M9.5 9a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .9-1 1.6V14M12 17.5h.01M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z"
        const val ICON_BUG = "M9 3.5l1.5 1.5M15 3.5 13.5 5M9 7.5a3 3 0 0 1 6 0M12 20c-3.3 0-6-2.7-6-6v-2.5A3.5 3.5 0 0 1 9.5 8h5a3.5 3.5 0 0 1 3.5 3.5V14c0 3.3-2.7 6-6 6ZM12 20v-8M6 13H3M21 13h-3M6.3 9.5 4 8M17.7 9.5 20 8M6.6 17 4.5 19M17.4 17l2.1 2"
        /** Lucide "star" (ISC). */
        const val ICON_RATE = "M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.122 2.122 0 0 0 1.597-1.16z"
        const val ICON_FEEDBACK = "M4 5h16v11H8l-4 4z"
        const val ICON_RESTORE = "M4 12a8 8 0 1 0 2.3-5.6M4 4v4h4"
        const val ICON_MANAGE = "M3 6h18v12H3zM3 10h18M7 15h4"
        /** Infinity loop (lifetime). */
        const val ICON_SWITCH = "M12 12c-2-2.7-3.6-4-5.5-4a4 4 0 0 0 0 8c1.9 0 3.5-1.3 5.5-4Zm0 0c2 2.7 3.6 4 5.5 4a4 4 0 0 0 0-8c-1.9 0-3.5 1.3-5.5 4Z"
    }
}
