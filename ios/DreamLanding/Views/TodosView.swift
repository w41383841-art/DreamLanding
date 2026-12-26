import SwiftUI

struct TodosView: View {
    @ObservedObject var config = DreamConfigStore.shared

    @State private var todos: [TodoItem] = []
    @State private var newTitle = ""
    @State private var newDue = ""
    @State private var newPrio = 2
    @State private var isLoading = false
    @State private var isSending = false
    @State private var errorMsg: String?

    private var pendingItems: [TodoItem] { todos.filter { !$0.done } }
    private var doneItems: [TodoItem] { todos.filter { $0.done } }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                addCard

                if let errorMsg {
                    Text(errorMsg)
                        .font(.caption)
                        .foregroundStyle(DreamTheme.terracotta)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }

                if isLoading && todos.isEmpty {
                    ProgressView()
                        .padding(.top, 30)
                } else if todos.isEmpty {
                    emptyCard
                } else {
                    if !pendingItems.isEmpty {
                        sectionCard(title: "待办", count: pendingItems.count, items: pendingItems)
                    }
                    if !doneItems.isEmpty {
                        sectionCard(title: "已完成", count: doneItems.count, items: doneItems)
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 30)
        }
        .background(DreamTheme.paperBackground.ignoresSafeArea())
        .navigationTitle("待办")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .refreshable { await load() }
    }

    // MARK: - 添加卡片

    private var addCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("记一件小事")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.inkPrimary)

            TextField("要做什么…", text: $newTitle)
                .font(.subheadline)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(DreamTheme.paperBackground)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))

            HStack(spacing: 8) {
                TextField("截止（可选，如 明天）", text: $newDue)
                    .font(.caption)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(DreamTheme.paperBackground)
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))

                Button {
                    newPrio = newPrio == 1 ? 2 : (newPrio == 2 ? 3 : 1)
                } label: {
                    Text(prioLabel(newPrio))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(DreamTheme.inkPrimary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(DreamTheme.softSurface)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Button {
                    Task { await addTodo() }
                } label: {
                    Text(isSending ? "…" : "添加")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.pillDarkFg)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 9)
                        .background(DreamTheme.pillDarkBg)
                        .clipShape(Capsule())
                }
                .disabled(newTitle.trimmingCharacters(in: .whitespaces).isEmpty || isSending || !config.isConfigured)
            }
        }
        .padding(16)
        .bentoCard(color: DreamTheme.bentoPink, cornerRadius: 22)
    }

    private var emptyCard: some View {
        VStack(spacing: 6) {
            Text("🌿")
                .font(.title2)
            Text("还没有待办")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(DreamTheme.inkPrimary)
            Text(AppBranding.emptyTodosText)
                .font(.caption)
                .foregroundStyle(DreamTheme.inkSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
        .sketchCard(cornerRadius: 22)
    }

    // MARK: - 列表

    private func sectionCard(title: String, count: Int, items: [TodoItem]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(title)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                Text("\(count)")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(DreamTheme.bentoInkText)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(DreamTheme.bentoButter)
                    .clipShape(Capsule())
                Spacer()
            }

            ForEach(items) { item in
                todoRow(item)
                if item.id != items.last?.id {
                    Divider().overlay(DreamTheme.inkBorder.opacity(0.5))
                }
            }
        }
        .padding(16)
        .sketchCard(cornerRadius: 22)
    }

    private func todoRow(_ item: TodoItem) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Button {
                Task { await toggle(item) }
            } label: {
                Image(systemName: item.done ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(item.done ? Color(red: 0.84, green: 0.43, blue: 0.54) : Color(red: 0.84, green: 0.43, blue: 0.54).opacity(0.65))
            }
            .buttonStyle(.plain)

            VStack(alignment: .leading, spacing: 3) {
                Text(item.title)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(item.done ? DreamTheme.inkSecondary : DreamTheme.inkPrimary)
                    .strikethrough(item.done, color: DreamTheme.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)

                HStack(spacing: 6) {
                    if let due = item.dueText, !due.isEmpty {
                        Text("🕐 \(due)")
                            .font(.caption2)
                            .foregroundStyle(DreamTheme.inkSecondary)
                    }
                    if item.prio == 1 {
                        Text("要紧")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(DreamTheme.terracotta)
                    }
                }
            }

            Button {
                Task { await remove(item) }
            } label: {
                Image(systemName: "trash")
                    .font(.caption)
                    .foregroundStyle(DreamTheme.inkSecondary.opacity(0.7))
            }
            .buttonStyle(.plain)
        }
        .padding(.vertical, 4)
    }

    // MARK: - 操作

    private func prioLabel(_ p: Int) -> String {
        switch p {
        case 1: return "要紧"
        case 3: return "随缘"
        default: return "普通"
        }
    }

    private func load() async {
        guard config.isConfigured else {
            errorMsg = "还没配置 Mac 服务端地址与 Token"
            return
        }
        isLoading = true
        errorMsg = nil
        defer { isLoading = false }
        do {
            todos = try await DreamAPIClient.shared.listTodos()
        } catch {
            errorMsg = "加载失败：\(error.localizedDescription)"
        }
    }

    private func addTodo() async {
        let title = newTitle.trimmingCharacters(in: .whitespaces)
        guard !title.isEmpty else { return }
        isSending = true
        errorMsg = nil
        defer { isSending = false }
        do {
            let due = newDue.trimmingCharacters(in: .whitespaces)
            let item = try await DreamAPIClient.shared.createTodo(
                title: title,
                dueText: due.isEmpty ? nil : due,
                prio: newPrio
            )
            todos.insert(item, at: 0)
            newTitle = ""
            newDue = ""
            newPrio = 2
        } catch {
            errorMsg = "添加失败：\(error.localizedDescription)"
        }
    }

    private func toggle(_ item: TodoItem) async {
        errorMsg = nil
        do {
            let updated = try await DreamAPIClient.shared.toggleTodo(id: item.id, done: !item.done)
            if let idx = todos.firstIndex(where: { $0.id == item.id }) {
                todos[idx] = updated
            }
        } catch {
            errorMsg = "操作失败：\(error.localizedDescription)"
        }
    }

    private func remove(_ item: TodoItem) async {
        errorMsg = nil
        do {
            try await DreamAPIClient.shared.deleteTodo(id: item.id)
            todos.removeAll { $0.id == item.id }
        } catch {
            errorMsg = "删除失败：\(error.localizedDescription)"
        }
    }
}
