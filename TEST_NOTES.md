# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV

## Rewind Anytime

## Recordings


## Sports

## Other
- Faster start: Home now shows each add-on catalog straight away from the copy saved last time, then refreshes it in the background (copies under 10 minutes old are used as they are, copies over 7 days old are thrown away). Before, every catalog was downloaded again at each start.
- Going back to On Demand (or the guide) from the side menu after a search now shows the page itself, not the old search.
- Modern search: the tabs decide what's searched, wherever search is opened. Everything now always includes your add-ons' movies & series (the "Include movies & series" switch is gone), and the old "Search from the guide / On Demand shows" switches are hidden in Settings with the Modern look.
- Modern guide: less empty space between the info panel and the times, to make room for another channel row and less empty space under the last row (rows keep their size).
- Modern guide: the group name over the channel list is gone (◀ opens the groups). Past shows now say the day (e.g. "Mon 14 Dec") instead of just "Earlier" when they aren't today. Back after going into catch-up returns to what's on now and resets the guide, so one tap of ◀ opens the groups again.
