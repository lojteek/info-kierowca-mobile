import IKCore
import SwiftUI
import UIKit

/// Colors and small building blocks shared by all screens.
enum Theme {
    // Brand colors, taken from the logo.
    static let blue = Color(red: 0.12, green: 0.36, blue: 0.85)      // #1F5BD8
    static let indigo = Color(red: 0.26, green: 0.22, blue: 0.79)    // #4338CA
    static let mint = Color(red: 0.20, green: 0.88, blue: 0.63)      // #34E0A1, the radar blip
    // Status colors, used sparingly.
    static let green = Color(red: 0.05, green: 0.62, blue: 0.43)     // found / free
    static let teal = Color(red: 0.07, green: 0.72, blue: 0.54)
    static let orange = Color(red: 0.93, green: 0.45, blue: 0.12)    // needs attention
    static let amber = Color(red: 0.96, green: 0.69, blue: 0.13)
    static let red = Color(red: 0.86, green: 0.22, blue: 0.24)       // errors, destructive
    // Neutrals with a hint of the brand blue.
    static let slate = Color(red: 0.28, green: 0.35, blue: 0.52)
    static let slateLight = Color(red: 0.45, green: 0.52, blue: 0.68)

    static let background = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.04, green: 0.06, blue: 0.13, alpha: 1)
        : UIColor(red: 0.96, green: 0.97, blue: 0.98, alpha: 1) })
    static let card = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.08, green: 0.11, blue: 0.18, alpha: 1)
        : .white })
    static let cardAlt = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.12, green: 0.15, blue: 0.25, alpha: 1)
        : UIColor(red: 0.93, green: 0.95, blue: 0.98, alpha: 1) })

    /// Text on mint: deep navy, the same in light and dark.
    static let ink = Color(red: 0.04, green: 0.08, blue: 0.20)
    /// Thin card outline, visible mostly in dark mode.
    static let hairline = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(white: 1, alpha: 0.07)
        : UIColor(red: 0.12, green: 0.36, blue: 0.85, alpha: 0.08) })

    static func day(_ date: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "dd.MM.yyyy"
        return f.string(from: date)
    }

    static let months = ["STY", "LUT", "MAR", "KWI", "MAJ", "CZE", "LIP", "SIE", "WRZ", "PAŹ", "LIS", "GRU"]
    static let monthsLong = ["stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca", "lipca", "sierpnia",
                             "września", "października", "listopada", "grudnia"]
    static let weekdays = ["niedziela", "poniedziałek", "wtorek", "środa", "czwartek", "piątek", "sobota"]
    static let weekdaysShort = ["nd.", "pon.", "wt.", "śr.", "czw.", "pt.", "sob."]

    static func weekdayIndex(_ day: LocalDay) -> Int {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = LocalDay.warsaw
        return cal.component(.weekday, from: day.date()) - 1
    }

    static func daysFromToday(_ day: LocalDay) -> Int {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = LocalDay.warsaw
        return cal.dateComponents([.day], from: LocalDay.today().date(), to: day.date()).day ?? 0
    }

    static func relative(_ day: LocalDay) -> String {
        let n = daysFromToday(day)
        switch n {
        case ..<1: return "dziś"
        case 1: return "jutro"
        default: return "za \(n) dni"
        }
    }

    static func time(_ date: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        return f.string(from: date)
    }
}

struct CardModifier: ViewModifier {
    var padding: CGFloat = 16

    func body(content: Content) -> some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.card, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(Theme.hairline, lineWidth: 1))
            .shadow(color: .black.opacity(0.05), radius: 12, x: 0, y: 4)
    }
}

/// The big top card: brand glow in a corner, outlined, roomier.
struct HeroCardModifier: ViewModifier {
    func body(content: Content) -> some View {
        content
            .padding(22)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                ZStack {
                    Theme.card
                    RadialGradient(colors: [Theme.blue.opacity(0.30), .clear], center: .topTrailing, startRadius: 0, endRadius: 260)
                    RadialGradient(colors: [Theme.mint.opacity(0.10), .clear], center: .bottomLeading, startRadius: 0, endRadius: 200)
                }
                .clipShape(RoundedRectangle(cornerRadius: 30, style: .continuous))
            }
            .overlay(RoundedRectangle(cornerRadius: 30, style: .continuous)
                .strokeBorder(LinearGradient(colors: [Theme.blue.opacity(0.45), Theme.hairline], startPoint: .topTrailing, endPoint: .bottomLeading), lineWidth: 1))
            .shadow(color: Theme.blue.opacity(0.12), radius: 18, x: 0, y: 8)
    }
}

extension View {
    func card(padding: CGFloat = 16) -> some View { modifier(CardModifier(padding: padding)) }
    func heroCard() -> some View { modifier(HeroCardModifier()) }
}

/// Small rounded square with a white symbol, like in the iOS Settings app.
struct IconBadge: View {
    let systemName: String
    let color: Color
    var size: CGFloat = 30

    var body: some View {
        Image(systemName: systemName)
            .font(.system(size: size * 0.48, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(
                LinearGradient(colors: color == Theme.blue ? [Theme.blue, Theme.indigo] : [color.opacity(0.85), color],
                               startPoint: .topLeading, endPoint: .bottomTrailing),
                in: RoundedRectangle(cornerRadius: size * 0.28, style: .continuous)
            )
    }
}

struct SectionTitle: View {
    let title: String
    var trailing: String?

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title.uppercased()).font(.footnote.weight(.bold)).tracking(1).foregroundStyle(.secondary)
            Spacer()
            if let trailing { Text(trailing).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary) }
        }
        .padding(.horizontal, 4)
        .padding(.top, 8)
    }
}

/// Capsule with an icon and short text.
struct Pill: View {
    let icon: String?
    let text: String
    var tint: Color = .secondary
    var filled = false

    var body: some View {
        HStack(spacing: 4) {
            if let icon { Image(systemName: icon).font(.caption2.weight(.bold)) }
            Text(text).font(.caption.weight(.semibold)).lineLimit(1)
        }
        .fixedSize()
        .padding(.horizontal, 9)
        .padding(.vertical, 5)
        .foregroundStyle(filled ? Color.white : tint)
        .background(filled ? tint : tint.opacity(0.13), in: Capsule())
    }
}

/// A tear-off calendar page: month on top, day number below.
struct DateBadge: View {
    let day: LocalDay
    var highlighted: Bool

    var body: some View {
        VStack(spacing: 0) {
            Text(Theme.months[day.month - 1])
                .font(.system(size: 11, weight: .heavy))
                .frame(maxWidth: .infinity)
                .padding(.vertical, 3)
                .foregroundStyle(.white)
                .background(highlighted ? Theme.blue : Theme.slateLight)
            Text("\(day.day)")
                .font(.system(size: 24, weight: .bold, design: .rounded))
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .foregroundStyle(.primary)
        }
        .frame(width: 54, height: 58)
        .background(Theme.cardAlt)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(highlighted ? Theme.blue.opacity(0.35) : Color.secondary.opacity(0.15), lineWidth: 1)
        )
    }
}

/// Lays out children left to right, wrapping to new lines.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, lineHeight: CGFloat = 0, maxX: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width {
                x = 0
                y += lineHeight + spacing
                lineHeight = 0
            }
            x += size.width + spacing
            maxX = max(maxX, x - spacing)
            lineHeight = max(lineHeight, size.height)
        }
        return CGSize(width: min(maxX, width), height: y + lineHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, lineHeight: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX {
                x = bounds.minX
                y += lineHeight + spacing
                lineHeight = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            lineHeight = max(lineHeight, size.height)
        }
    }
}

/// Button style with a gentle press effect.
struct PressableStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .opacity(configuration.isPressed ? 0.85 : 1)
            .animation(.easeOut(duration: 0.15), value: configuration.isPressed)
    }
}
