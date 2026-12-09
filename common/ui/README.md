# Paperplane design system

The Compose theme and shared controls live in this module. The [visual acceptance document](../../design/penpot-acceptance.md) records the approved layouts and interactions.

| Element | Rules for its implementation |
|---|---|
| Color, type and shapes | Name tokens by purpose. Keep Paperplane's current palette and Manrope typography. Keep per-component defaults with the theme. |
| `Action`, `IconAction`, `LabeledSwitch`, `Heading`, `Busy` | Use the same component family for the same interaction. The switch takes a label, a checked value and a change callback. Shared labels live in Compose resources. |
| `PairingCodeScreen`, `BrowserWaiting`, `QrWithAddress` | The feature provides the pairing instructions and actions. The QR card stays square, including its background. |
| Playback controls | `TimelineRow`, `PlayerButton` and `TransportOverlay` take display values and emit UI commands. Music and Video translate their playback models at the presentation boundary. |
| Focus | The TV ring uses a 4 dp gap and 2 dp stroke. Restore the selected tab or control after returning, with a fallback if the previous item is gone. Check both edges of clipped lists and grids. |
| Motion | Keep durations and easing in the theme. Observe reduced motion. Keep the background and mark mounted across home and device-settings transitions. |
| Adaptation | Cover TV at 1280 × 720, tablet at 1280 × 800 and at 800 × 1280. Layout follows available constraints. TV exposes remote keyboard and D-pad behavior. |

Use the Compose Styles API in the design-system implementation for state-dependent styling. Keep the experimental dependencies and opt-in inside the UI module. Give each reusable composable one outer `Modifier` and a descriptive name. Keep permissions, pairing messages and policy in the feature screen. Document and exercise component semantics, enabled and disabled states, focus, touch, reduced motion and content scaling. [Compose Styles update](https://developer.android.com/develop/ui/compose/styles/styles-update)

The text, icon and player buttons share fill and interaction styles. Player buttons take an explicit transport or disconnect variant. The switch resolves its track and thumb colors in its draw modifier. The QR-and-address component takes a QR size and applies its outer modifier to the card and caption together. The backdrop builds a bounded loop of alpha masks on a worker and draws one mask per frame. Reduced motion keeps a single frame.
