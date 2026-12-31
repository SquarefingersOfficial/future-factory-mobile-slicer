import SwiftUI
import Shared

/// Tappable stand-in of the search field (menu page, tablet left pane); tapping opens search mode with a focused field.
struct SearchPillView: View {
    let labels: EditLabels
    let editor: SettingsEditor
    var glass: Bool = false

    var body: some View {
        Button { editor.onSearchOpened() } label: {
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass").font(.scaled(15)).foregroundStyle(Theme.secondary)
                Text(labels.searchAllSettings).font(.scaled(17)).foregroundStyle(Theme.secondary)
                Spacer()
            }
            .padding(.horizontal, 14).frame(minHeight: 48)
            .background { if !glass { Capsule().fill(Theme.tint(0.06)) } }
            .glassEffect(glass ? .regular : .identity, in: Capsule())
        }
        .buttonStyle(.plain)
    }
}

/// Phone search mode: results, the focused field with a close button at the bottom (above the keyboard). No Cancel / Save header:
/// the field's close button leaves search.
struct SearchPageView: View {
    let search: SearchState
    let state: EditState
    let editor: SettingsEditor
    let showHeader: Bool

    var body: some View {
        VStack(spacing: 0) {
            SearchResultsView(search: search, labels: state.labels, editor: editor)
            SearchFieldView(search: search, labels: state.labels, editor: editor, closeButton: true)
                .padding(.horizontal, 16).padding(.vertical, 8)
        }
    }
}

/// Focused field. Local text per the text input contract; every change goes to `onSearchQueryChanged`.
struct SearchFieldView: View {
    let search: SearchState
    let labels: EditLabels
    let editor: SettingsEditor
    let closeButton: Bool
    /// Phone search mode focuses the field on appear; the tablet field only focuses when tapped.
    var autoFocus = true
    @State private var text = ""
    @State private var sent = ""
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 8) {
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass").font(.scaled(15)).foregroundStyle(Theme.secondary)
                TextField(labels.searchAllSettings, text: $text)
                    .focused($focused)
                    .submitLabel(.search)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .font(.scaled(17))
                    .foregroundStyle(Theme.text)
                    .tint(Theme.accent)
                    .onSubmit { focused = false }
                if !text.isEmpty {
                    Button { text = "" } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.secondary.opacity(0.6))
                    }
                    .accessibilityLabel(labels.clearSearch)
                }
            }
            .padding(.horizontal, 14).frame(minHeight: 48)
            .background(closeButton ? Theme.row : Theme.tint(0.06), in: Capsule())
            if closeButton {
                Button { editor.onSearchClosed() } label: {
                    Image(systemName: "xmark").font(.scaled(16, weight: .semibold)).foregroundStyle(Theme.text)
                        .frame(width: 48, height: 48).background(Theme.row, in: Circle())
                }
                .accessibilityLabel(labels.close)
            }
        }
        .onAppear {
            text = search.query
            sent = search.query
            focused = autoFocus
        }
        .onChange(of: text) { _, next in
            if next != sent {
                sent = next
                editor.onSearchQueryChanged(query: next)
            }
        }
        // A query that did not come from this field (clear search, debug driver) replaces the text.
        .onChange(of: search.query) { _, next in
            if next != sent {
                sent = next
                text = next
            }
        }
    }
}

struct SearchResultsView: View {
    let search: SearchState
    let labels: EditLabels
    let editor: SettingsEditor

    var body: some View {
        let query = search.query.trimmingCharacters(in: .whitespaces)
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if query.isEmpty {
                    Text(search.hint).font(.scaled(15)).foregroundStyle(Theme.secondary)
                        .padding(.horizontal, 20).padding(.vertical, 16)
                } else if search.results.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(search.emptyText).font(.scaled(17)).foregroundStyle(Theme.text)
                        Button { editor.onSearchQueryChanged(query: "") } label: {
                            Text(labels.clearSearch).font(.scaled(15, weight: .bold)).foregroundStyle(Theme.accent)
                        }
                    }
                    .padding(.horizontal, 20).padding(.vertical, 16)
                } else {
                    Text(search.count).font(.scaled(13)).foregroundStyle(Theme.secondary)
                        .padding(.horizontal, 20).padding(.vertical, 8)
                    LazyVStack(spacing: 0) {
                        ForEach(Array(search.results.enumerated()), id: \.element.rowId) { index, result in
                            Button { editor.onSearchResultPicked(rowId: result.rowId) } label: {
                                ResultRowView(result: result, labels: labels)
                            }
                            .buttonStyle(.plain)
                            if index != search.results.count - 1 { Divider().padding(.leading, 16) }
                        }
                    }
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
                    .padding(.horizontal, 16)
                }
            }
        }
        .scrollDismissesKeyboard(.interactively)
    }
}

private struct ResultRowView: View {
    let result: SearchResult
    let labels: EditLabels

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 8) {
                    Text(Self.highlighted(result.label, result.matches)).font(.scaled(17, weight: .medium)).foregroundStyle(Theme.text)
                    if result.advancedOnly {
                        Text(labels.advancedTag).font(.scaled(10, weight: .bold)).foregroundStyle(Theme.text)
                            .padding(.horizontal, 8).padding(.vertical, 2)
                            .background(SettingsStyle.accentFill, in: Capsule())
                        if let badge = result.proBadge { ProBadge(label: badge, size: .small) }
                    }
                }
                Text(result.path).font(.scaled(13)).foregroundStyle(Theme.secondary)
                if let snippet = result.snippet {
                    Text(Self.highlighted(snippet, result.snippetMatches)).font(.scaled(13)).foregroundStyle(Theme.secondary).lineLimit(2)
                }
            }
            Spacer(minLength: 8)
            Text(result.value).font(.scaled(15)).foregroundStyle(Theme.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16).padding(.vertical, 10)
        .contentShape(Rectangle())
    }

    /// Flat start / end pairs from state drawn on a yellow background (no matching here).
    static func highlighted(_ text: String, _ ranges: [KotlinInt]) -> AttributedString {
        var out = AttributedString(text)
        let chars = Array(text)
        var i = 0
        while i + 1 < ranges.count {
            let start = max(0, min(Int(truncating: ranges[i]), chars.count))
            let end = max(start, min(Int(truncating: ranges[i + 1]), chars.count))
            let from = out.index(out.startIndex, offsetByCharacters: start)
            let to = out.index(out.startIndex, offsetByCharacters: end)
            out[from..<to].backgroundColor = Color(red: 1, green: 0.88, blue: 0.4)
            out[from..<to].foregroundColor = Color(red: 0.14, green: 0.1, blue: 0.09)
            i += 2
        }
        return out
    }
}
