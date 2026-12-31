import SwiftUI

struct SuggestionGrid: View {
    @Binding var settings: Settings

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Try g → ㄱ, ga → 가, han → 한 or hangul → 한글 on the English keyboard.")
                Text("Tap a cell, row or column. Swipe across for more scripts.").foregroundStyle(.secondary)
                HStack(alignment: .top, spacing: 4) {
                    VStack(spacing: 4) {
                        Text("Reading ↓").font(.caption.bold()).frame(height: 56)
                        ForEach(ScriptAxis.inputs) { input in
                            control(input.name, "All suggestions from " + input.name, input.row, width: 110)
                        }
                    }
                    ScrollView(.horizontal) {
                        HStack(spacing: 4) {
                            ForEach(ScriptAxis.outputs) { output in
                                VStack(spacing: 4) {
                                    control(output.name, "All suggestions in " + output.name, output.column, height: 56)
                                    ForEach(ScriptAxis.inputs) { input in
                                        control("", input.name + " to " + output.name, [input.id + ">" + output.id])
                                    }
                                }
                            }
                        }
                    }
                }
                control("A Taste of Cun readings", "A Taste of Cun readings", ["book_sumerian>cuneiform"], width: 210)
                Text("Proto-Sinaitic previews use early letter shapes. Tapping inserts the corresponding Egyptian sign.")
                    .font(.footnote).foregroundStyle(.secondary)
            }.padding()
        }
        .navigationTitle("Suggestion languages")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func control(_ title: String, _ label: String, _ pairs: Set<String>,
                         width: CGFloat = 86, height: CGFloat = 48) -> some View {
        let disabled = settings.disabledPairs ?? []
        let on = disabled.isDisjoint(with: pairs)
        let mixed = !on && !pairs.isSubset(of: disabled)
        return Button {
            settings.disabledPairs = on ? disabled.union(pairs) : disabled.subtracting(pairs)
        } label: {
            VStack(spacing: 2) {
                if !title.isEmpty { Text(title).font(.caption).lineLimit(2).minimumScaleFactor(0.75) }
                Image(systemName: on ? "checkmark" : mixed ? "minus" : "circle")
            }
            .frame(width: width, height: height)
            .foregroundStyle(on || mixed ? Color.accentColor : Color.secondary)
            .background((on || mixed ? Color.accentColor : Color.secondary).opacity(0.12), in: RoundedRectangle(cornerRadius: 9))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(label))
        .accessibilityValue(Text(on ? "On" : mixed ? "Partly enabled" : "Off"))
    }
}
