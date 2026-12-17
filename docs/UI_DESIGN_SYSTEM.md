# Interface design system

Use an original VIGIL wordmark with a narrow signal tick. Reserve “Always watching. Always aware.” for the authentication screen. The dashboard should answer three questions in order: what is down, when did it last run, and what changed?

## Layout and visual language

Use a compact navigation rail, a single page heading and one primary action per view. On Overview, place the current state counts and open incident count above the time-window selector and latency plot. Label current counts “Now” and windowed uptime “Successful checks”. Use a dense, ruled monitor table below. Keep surfaces flat with subtle borders. Avoid glass, ornamental gradients, decorative cards and oversized type. Borrow the information density and keyboard ergonomics of professional developer tools while retaining VIGIL's own composition.

| Token | Light | Dark |
| --- | --- | --- |
| Canvas / surface | #FAFAFA / #FFFFFF | #131416 / #1B1C1F |
| Primary / secondary text | #202323 / #5E6365 | #F1F2F2 / #ACB0B3 |
| Action / focus | #222726 / #1859A9 | #EDF0EF / #90BCFF |
| Up / down text | #196344 / #A12E35 | #8CDEB3 / #FFA2A7 |
| Separator | #DEDFE0 | #35373A |

Use locally served Geist Sans for interface text and Geist Mono for technical values. Use tabular numerals for metrics. Body 14–16 px, section headings 18 px, page title 26 px. Use a 4 px spacing grid, 6 px control radius and 44 px touch targets. Render Lucide icons with consistent strokes and accessible names on icon-only controls. Pair UP, DOWN, UNKNOWN and PAUSED with words and distinct symbols. Default to system theme and persist an explicit light/dark choice locally.

The internal library at `/internal/design-system` demonstrates tokens and controls with local examples. The VIGIL lockup pairs a split V with a narrow signal tick. Its signal-field artwork is a brand specimen. The token inspector exposes the active theme's CSS variables.

## Screens and interactions

| Screen | Task and data |
| --- | --- |
| Register / sign in | Label email and password inputs, expose validation near the field and support password managers. Registration success leads to login. Expiry returns to login with a clear explanation. |
| Overview | Read /dashboard and /monitors. Offer 24-hour, 7-day and 30-day windows. Draw Recharts latency from bucket avgDurationMs with gaps for nulls. Provide the values in an accessible table and report the snapshot time. |
| Monitor list / detail | Open a row by name. Show state, last check, URL and interval. Detail adds expected status, uptime, history with status/reason and incident opening/recovery times. Load more via nextCursor. Label open incidents “Ongoing”. |
| Create / edit | Label all MonitorInput fields, show units and permitted ranges, and explain public destinations and secret-free URLs. Keep entered values on failure. Disable duplicate submissions while saving. |
| Lifecycle actions | Pause/resume updates after server confirmation. Confirm deletion by naming the monitor and explaining history removal. Return focus to the invoking control or list heading after removal. |

Poll visible dashboard/detail data every 30 seconds, refresh after mutations and cancel superseded requests. Show skeletons on first load, a creation action for an empty list, and “No checks in this period” for null uptime. Preserve last good data on refresh error with timestamp and Retry. Announce successful saves, pauses and deletions via a polite live region. Show pending states for commands. Never invent observations or plot missing buckets as zero.

At 320 px use a single column, a menu button and labeled monitor rows. At 768 px allow two-column detail where content fits. At 1280 px show rail and full table. Provide visible focus, logical tab order, trapped dialog focus, Escape dismissal, reduced-motion support and text equivalents for charts. Verify normal text contrast ≥ 4.5:1 and essential controls/focus indicators ≥ 3:1 against adjacent colors in both themes.
