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
    let currencySymbol: String
    let monthlySpendText: String?
    let subtitleText: String
}

struct LedgerTimelineProvider: TimelineProvider {
    func placeholder(in context: Context) -> LedgerWidgetEntry {
        LedgerWidgetEntry(
            date: Date(),
            currencySymbol: "RM",
            monthlySpendText: nil,
            subtitleText: "Quick Record"
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (LedgerWidgetEntry) -> Void) {
        completion(loadEntry())
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<LedgerWidgetEntry>) -> Void) {
        let entry = loadEntry()
        let nextRefresh = Calendar.current.date(byAdding: .hour, value: 1, to: Date())
            ?? Date().addingTimeInterval(3600)
        completion(Timeline(entries: [entry], policy: .after(nextRefresh)))
    }

    private func loadEntry() -> LedgerWidgetEntry {
        // Use standard UserDefaults without custom App Group entitlements so the
        // unsigned IPA remains compatible with free Apple ID Sideloadly signing.
        let defaults = UserDefaults.standard
        let currency = defaults.string(forKey: "ledger_widget_currency") ?? "RM"
        let spend = defaults.string(forKey: "ledger_widget_monthly_spend")
        let subtitle = defaults.string(forKey: "ledger_widget_subtitle") ?? "Quick Record"
        return LedgerWidgetEntry(
            date: Date(),
            currencySymbol: currency,
            monthlySpendText: spend,
            subtitleText: subtitle
        )
    }
}

private struct LedgerSmallWidgetView: View {
    let entry: LedgerWidgetEntry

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

            if let spend = entry.monthlySpendText, !spend.isEmpty {
                Text("This Month")
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(LedgerWidgetPalette.slate500)
                Text("\(entry.currencySymbol) \(spend)")
                    .font(.system(size: 18, weight: .bold, design: .rounded))
                    .foregroundColor(LedgerWidgetPalette.slate900)
                    .minimumScaleFactor(0.75)
                    .lineLimit(1)
            } else {
                Text(entry.subtitleText)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(LedgerWidgetPalette.slate900)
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
    let entry: LedgerWidgetEntry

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

                if let spend = entry.monthlySpendText, !spend.isEmpty {
                    Text("\(entry.currencySymbol) \(spend)")
                        .font(.system(size: 14, weight: .bold, design: .rounded))
                        .foregroundColor(LedgerWidgetPalette.primaryTeal)
                        .lineLimit(1)
                } else {
                    Text(entry.subtitleText)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundColor(LedgerWidgetPalette.slate500)
                }
            }

            Text("Log a transaction or paste a bank alert in one tap.")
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
                LedgerMediumWidgetView(entry: entry)
            default:
                LedgerSmallWidgetView(entry: entry)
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
