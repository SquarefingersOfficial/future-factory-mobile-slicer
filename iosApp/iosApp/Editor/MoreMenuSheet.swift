import SwiftUI
import Shared

/// The "…" menu: Project section (Duplicate / Export 3MF / Rename project, projects AC21) and Tools section (phones: Arrange all; Select
/// all, Delete all). A bottom
/// sheet on phones, a popover at the button in the split view (tablet-layout AC27).
/// Mirror: `MoreMenu` in composeApp/.../ui/editor/EditorScreen.kt
struct MoreMenuSheet: View {
    let menu: ProjectMenuState
    let onProject: (ProjectAction) -> Void
    let onTool: (MoreTool) -> Void
    let dismiss: () -> Void

    var body: some View {
        if menu.popover {
            FittingPopover(width: 300) { content.padding(.horizontal, 8) }
        } else {
            ScrollView {
                content.padding(.horizontal, 24).padding(.top, 28).padding(.bottom, 12)
            }
            .tabletBarWidth()
            .frame(maxWidth: .infinity)
            .background(Theme.page)
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle(menu.projectTitle)
            ForEach(menu.items, id: \.action) { item in
                row(icon: item.action == .rename ? "pencil" : (item.action == .duplicate ? "plus.square.on.square" : "square.and.arrow.up"),
                    label: item.label, enabled: item.enabled) { onProject(item.action) }
            }
            if !menu.tools.isEmpty {
                sectionTitle(menu.toolsTitle)
                ForEach(menu.tools, id: \.tool) { tool in
                    row(icon: symbol(tool.tool), label: tool.label, enabled: tool.enabled, destructive: tool.destructive) { onTool(tool.tool) }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func symbol(_ tool: MoreTool) -> String {
        switch tool {
        case .selectall: return "checkmark.circle"
        case .deleteall: return "trash"
        default: return "square.grid.2x2"
        }
    }

    private func sectionTitle(_ title: String) -> some View {
        Text(title).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.accent).padding(.top, 12).padding(.bottom, 4)
    }

    private func row(icon: String, label: String, enabled: Bool, destructive: Bool = false, action: @escaping () -> Void) -> some View {
        Button {
            dismiss()
            action()
        } label: {
            HStack(spacing: 16) {
                Image(systemName: icon).font(.system(size: 18)).frame(width: 24)
                Text(label).font(.system(size: 17))
                Spacer(minLength: 0)
            }
            .foregroundStyle((destructive ? Theme.destructive : Theme.text).opacity(enabled ? 1 : 0.38))
            .frame(minHeight: 52)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }
}
