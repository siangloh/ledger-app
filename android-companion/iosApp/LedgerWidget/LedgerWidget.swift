import Foundation
import SwiftUI
import WidgetKit

private enum LedgerWidgetDeepLink {
    static let addURL = URL(string: "ledgerapp://add")!
    static let smartPasteURL = URL(string: "ledgerapp://smart-paste")!
}

private enum LedgerWidgetPalette {
    static let primaryTeal = Color(red: 0.051, green: 0.580, blue: 0.533)
    static let tealSoft = Color(red: 0.941, green: 0.992, blue: 0.980)
    static let slate900 = Color(red: 0.059, green: 0.090, blue: 0.165)
    static let slate500 = Color(red: 0.392, green: 0.455, blue: 0.545)
    static let cardSurface = Color(red: 0.973, green: 0.980, blue: 0.988)
}

struct LedgerWidgetEntry: TimelineEntry {
    let date: Date
}

struct LedgerTimelineProvider: TimelineProvider {
    func placeholder(in context: Context) -> LedgerWidgetEntry {
        LedgerWidgetEntry(date: Date())
    }

    func getSnapshot(in context: Context, completion: @escaping (LedgerWidgetEntry) -> Void) {
        completion(LedgerWidgetEntry(date: Date()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<LedgerWidgetEntry>) -> Void) {
        let entry = LedgerWidgetEntry(date: Date())
        completion(Timeline(entries: [entry], policy: .never))
    }
}

private struct LedgerSmallWidgetView: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                Image(systemName: "book.closed.fill")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundColor(LedgerWidgetPalette.primaryTeal)
                Text("Ledger")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundColor(LedgerWidgetPalette.slate900)
                Spacer()
            }

            Spacer(minLength: 2)

            VStack(alignment: .leading, spacing: 2) {
                Text("Quick Actions")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(LedgerWidgetPalette.slate900)
                    .lineLimit(1)
                Text("One-tap expense entry")
                    .font(.system(size: 11, weight: .regular))
                    .foregroundColor(LedgerWidgetPalette.slate500)
                    .lineLimit(2)
            }

            Spacer(minLength: 2)

            HStack(spacing: 5) {
                Image(systemName: "plus.circle.fill")
                    .font(.system(size: 13, weight: .semibold))
                Text("Add Expense")
                    .font(.system(size: 12, weight: .semibold))
                    .lineLimit(1)
            }
            .foregroundColor(.white)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 7)
            .background(LedgerWidgetPalette.primaryTeal)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .widgetURL(LedgerWidgetDeepLink.addURL)
    }
}

private struct LedgerMediumWidgetView: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center) {
                HStack(spacing: 6) {
                    Image(systemName: "book.closed.fill")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(LedgerWidgetPalette.primaryTeal)
                    Text("Ledger")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(LedgerWidgetPalette.slate900)
                }

                Spacer()

                Text("Quick Actions")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundColor(LedgerWidgetPalette.slate500)
            }

            Text("Log a transaction or smart-paste a bank alert in one tap.")
                .font(.system(size: 12, weight: .regular))
                .foregroundColor(LedgerWidgetPalette.slate500)
                .lineLimit(2)

            Spacer(minLength: 0)

            HStack(spacing: 10) {
                Link(destination: LedgerWidgetDeepLink.addURL) {
                    HStack(spacing: 6) {
                        Image(systemName: "plus.circle.fill")
                            .font(.system(size: 14, weight: .semibold))
                        Text("Quick Add")
                            .font(.system(size: 13, weight: .semibold))
                            .lineLimit(1)
                    }
                    .foregroundColor(.white)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(LedgerWidgetPalette.primaryTeal)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                Link(destination: LedgerWidgetDeepLink.smartPasteURL) {
                    HStack(spacing: 6) {
                        Image(systemName: "doc.on.clipboard.fill")
                            .font(.system(size: 14, weight: .semibold))
                        Text("Smart Paste")
                            .font(.system(size: 13, weight: .semibold))
                            .lineLimit(1)
                    }
                    .foregroundColor(LedgerWidgetPalette.primaryTeal)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(LedgerWidgetPalette.tealSoft)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(LedgerWidgetPalette.primaryTeal.opacity(0.25), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
            }
        }
        .widgetURL(LedgerWidgetDeepLink.addURL)
    }
}

struct LedgerWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    let entry: LedgerWidgetEntry

    var body: some View {
        Group {
            switch family {
            case .systemMedium:
                LedgerMediumWidgetView()
            default:
                LedgerSmallWidgetView()
            }
        }
        .ledgerWidgetContainerBackground()
    }
}

private extension View {
    @ViewBuilder
    func ledgerWidgetContainerBackground() -> some View {
        if #available(iOS 17.0, *) {
            self.containerBackground(for: .widget) {
                LedgerWidgetPalette.cardSurface
            }
        } else {
            self.padding(14)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(LedgerWidgetPalette.cardSurface)
        }
    }
}

struct LedgerQuickWidget: Widget {
    let kind: String = "LedgerQuickWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LedgerTimelineProvider()) { entry in
            LedgerWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("Ledger")
        .description("Quickly add an expense or smart-paste a bank alert.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

@main
struct LedgerWidgetBundle: WidgetBundle {
    var body: some Widget {
        LedgerQuickWidget()
    }
}
