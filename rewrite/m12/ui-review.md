# M12: the side-by-side UI review (owner's guide)

Written 2026-12-31 against `origin/master` and `origin/next` at `0773b7fd1f`, with the unmerged Settings port
(`origin/web-port-settings`, PR #823, at `444c6eb05c`) read separately. The review was read-only: the code was
compared and nothing was built or run. Every claim cites both sides. Run the session on a candidate built from a
`next` that already has #823: without it, Settings, About, Credits, the setup and To acquire's actions are still the
re-made versions (§11).

The bar is the owner's: next should **look like master**, keeping the differences already agreed, as a starting point
for further work. Pixel parity is not the goal, and agents check the functionality. The guide takes about an hour:
roughly 25 minutes on Explore (§2–§7), 15 on Library and Research (§8–§10), 15 on the rest, and 5 on the phone layout.

Abbreviations:
- **M:** `origin/master:modules/web/src/main/scala/com/histmersion/web/`
- **M-css:** `origin/master:modules/server/src/main/resources/web/style.css`
- **N:** `modules/web/src/main/scala/com/histmersion/web/` on next
- **N-css:** `modules/web-kernel/src/main/css/style.css` on next
- **WPS:** the same paths on `origin/web-port-settings`

## 0. The verdict of 2026-12-28, and where each complaint stands

| complaint (2026-12-28) | today on next | evidence |
|---|---|---|
| filters missing | **addressed.** Master's panel is ported: Words, Place, Period, Topic, More filters (Authors, Status, Tags, Published between), Active filters with Clear all, and the fold rail. What is left: picked places are not drawn on the map, and Published between is two number boxes, not master's slider | N explore/FiltersPanel.scala:33-140, 207-240 vs M FilterBar.scala:225-315, 363-413; M PlacesInput.scala:358-500 |
| sources, events and pictures gone from the map | **addressed for what is drawn.** Findings, sites, events, pictures, boundaries and notes are all drawn again. What is left: every site has the same icon, every event has the same icon, and pictures are triangles, where master had one icon per site type and event kind and a photo-print shape | N explore/PointPanel.scala:196-205, 409-462; N explore/PointLayers.scala:98-104; N explore/MapKey.scala:49-63 vs M PointKinds.scala:31-405, M MapKey.scala:25-60 |
| map type switching broken | **addressed.** The Background map select restyles the map, and a missing offline map falls back to Standard | N explore/ExplorePage.scala:230-231, 318-324, 438-472; N explore/BaseStyle.scala:24-55 vs M BaseMaps.scala:356-398 |
| timeline and histogram colouring gone | **addressed.** The period ramp fills the curve (`tl-ramp-0..4`) and colours the markers | N explore/timeline/Timeline.scala:328-340, 520-528; N-css:4591-4606; N explore/PointPanel.scala:270-276 vs M TimelineView.scala:300-353 |
| themes not ported | **mostly addressed.** The light, dark and system token blocks carry master's values, and there is a System → Light → Dark button. Three gaps remain: a flash on reload, the reading pages not following the choice, and the button hidden without the settings permission | N shell/Theme.scala:15-63, N shell/TopBar.scala:69-102, N-css:1713, 1764, 1815 vs M Theme.scala:62-74, master `web/theme.js` |
| Explore ignoring its specification | **partly.** The spec says "Every row is a link: a click shows the item's detail in place of the results", and "a site click also filters the lists by that place". On next, event and place rows leave Explore for their pages, picture rows do nothing, and a marker click opens one generic popup | master `docs/user-guide/exploring/web-ui.md:67-68, 214`; N explore/results/Sidebar.scala:657, 688, 712-724; N explore/PointPanel.scala:372-407 |
| Library "re-made" rather than ported | **addressed.** The page, list, table, reading pane, shelves, editor and merge review are real ports, with master's class names (21/21 `reading-*`, 8/8 `shelf-*`, 14/16 `library-*`). What is left: the upload progress bar, and noisy bookmark rows | N library/LibraryPage.scala:139-200, LibraryLists.scala:154-295, ReadingPane.scala:120-150 vs M library/LibraryPage.scala:36-60, LibraryTable.scala:50-124 |
| Research unreadable | **mostly addressed.** Overview, State, Decisions, Models, and the run, manager and goal pages are ported. Still re-made: link hover cards, Activity rows, the background jobs list (a placeholder), the job page, and the goal and work-list forms | N automation/OverviewView.scala:32-112, research/StateView.scala, automation/DecisionsView.scala:66-140; N activity/Activity.scala:75-76; N shell/Preview.scala:36-80 vs M Preview.scala |

In short: the eight complaints are now five addressed, two mostly addressed and one partly. What remains is
**behaviour on click and hover**, **marker icons**, and **four pages that are still re-made**: the jobs list,
Activity rows, hover previews and the job page.

## 1. Header and navigation

**Master.**
- Top bar (M TopBar.scala:30-65, M-css:268-325):
  - the dashed "H" mark and "Histmersion";
  - the tabs Explore / Library / Research / Settings, the current one underlined;
  - a search box with a `/` hint;
  - an agents pill: a dot, with a hollow ring when paused (M TopBar.scala:128-140);
  - a decisions pill, shown only when something waits ("3 need your decision", M TopBar.scala:144-162);
  - the theme button and Help.
- Side menus with has-news counts on Decisions, Goals, Backlog, To acquire and Activity, and a note under the
  Research menu (M Pages.scala:160-178). Decisions and Models are hidden when agents are off (M Pages.scala:167).
- The first run redirects to `/setup` (M App.scala:78-79).

**Next.**
- The same bar, ported nearly rule for rule: `.shell-bar`, `.place-tab` (N shell/TopBar.scala:24-49,
  N shell/TopSearch.scala:15-45).
- The same 232 px side menu (N shell/Shell.scala:194-212).
- The pills were re-made (N automation/TopPills.scala:34-80).
- Windows keep master's chrome and taskbar (N windows/Desk.scala:82-145).

**Remaining differences.**
- The decisions pill is always shown, reading "No decisions wait" or "3 decisions wait" (N TopPills.scala:77-80).
- On a phone the decisions pill is an empty box, because `.is-phone .pill-text{display:none}` hides its text and no
  count is shown alone (N-css:6497). Master showed the count alone.
- The agents pill has no hollow ring when paused (N TopPills.scala:41).
- Has-news counts: on next only Decisions has one (N automation/SideCount.scala:24). WPS adds Backlog and To acquire
  (WPS shell/Notices.scala:53-58). Goals and Activity have none.
- There is no first-run redirect to the setup: nothing reads `setupDue`, and WPS hard-codes it to false (WPS
  Composition.scala:875).
- No favicon, no Research side note, and Decisions and Models are listed even with agents off.

**Try in both tabs.**
1. Look at the top bar. Same means: the H mark, four tabs with the current one underlined, search with `/`, the pills,
   the theme button and Help, in that order.
2. Press `/` outside a field. Same means: the search takes the focus.
3. Research: compare the side menu items and their counts. Expect fewer counts on next.
4. With no decision open: master shows no decisions pill, next shows "No decisions wait".
5. Open a source window, minimise it, restore it from the taskbar, and close it with Esc. Same means: the same title
   bar buttons and taskbar.

## 2. Explore: the map and the base map types

**Master.**
- "Background map" in the Layers panel: a select and an options popup (M BaseMaps.scala:356-398).
- A map that is not downloaded is labelled "— not downloaded" or "— needs the full download", and the online maps are
  hidden in local-only mode (M BaseMaps.scala:43-52).
- The map foot holds the credits, the terrain notice ("Today's terrain… Why?"), a no-GPU notice and a missing-map
  notice (M BaseMaps.scala:54-71, 232-300).

**Next.**
- The same five bases (N explore/BaseMap.scala:6-11).
- The same popup: Names, Language, Contour lines, Sea depth, Map motion, Reset (N explore/ExplorePage.scala:474-617).
- Zoom buttons and the map actions menu (ExplorePage.scala:390-436).
- Master's credits box (N explore/MapFoot.scala).

**Remaining differences.**
- The option labels never say "not downloaded", and the online maps are not hidden in local-only mode
  (N ExplorePage.scala:447-449).
- There is no terrain notice and no no-GPU notice. The missing-map notice is a status line above the map, not in the
  foot.

**Try.**
1. Layers → Background map: compare the five options and their suffixes.
2. Choose Physical, open the options, and toggle Contour lines and Sea depth. Same means: the map redraws the same
   way.
3. Choose Standard. Same means: the popup says that names, contours and depth apply only to Readable and Physical.
4. Readable with the language set to Deutsch. Same means: the same place names.
5. Pan once. Same means: the credits fold to an (i) button.

## 3. Explore: the layers panel

**Master.**
- "Layers · n of 6 on": Sources, Boundaries (with "States shown"), Sites (with type, and "Also show sites with no
  known date"), Media, Events, My notes (M ViewportToggle.scala:46-193).
- The type, kind and tier choices are icon dropdowns.
- Event kinds offer the full taxonomy: all natural or all human, plus each kind (M LayerFilters.scala).
- Provider and licence choices show their proper titles (M ViewportToggle.scala:79-93).

**Next.**
- The same order, labels and count text (N explore/PointPanel.scala:59-68, ExplorePage.scala:77, 333-341).
- States shown (PointPanel.scala:94-108) and the undated box (PointPanel.scala:165-181).
- Plain selects (PointPanel.scala:120-160).

**Remaining differences.**
- Event kind offers only "natural" and "human" (N PointPanel.scala:149).
- No icons in the choices, and no hints on the tiers.
- Provider and licence show raw keys (PointPanel.scala:131-142, 490-494).
- Next adds Source kind and Picture kind choices (N explore/PointLayers.scala:107-111).

**Try.**
1. Open Layers and compare the count line and the order.
2. Events on, then open Event kind. Master lists battle, siege, eruption and so on, with icons.
3. Media on: compare the provider and licence names.
4. Sites on, then "Also show sites with no known date", first without a period and then with one. Same means: the box
   is disabled once a period is set.

## 4. Explore: what is drawn on the map

**Master.**
- Findings: diamonds with a source-kind icon.
- Sites: circles with an icon per site type.
- Events: rounded squares with an icon per event kind, the tier shown by the fill.
- Pictures: a photo-print shape.
- Count bubbles.
- Name labels on regional events and boundary areas.

(M PointKinds.scala:31-405, M MapLabels.scala:23-320, M MapKey.scala:25-99.)

**Next.**
- Glyph diamonds, circles and squares, a triangle for pictures, and count bubbles with white rings
  (N PointLayers.scala:98-104, N explore/MarkerGlyph.scala:41-63, N explore/PointCloud.scala:330-360).
- Area labels as a MapLibre symbol layer (N explore/Regions.scala:80-88). This is agreed: migration §6, "M10 S3: the
  map's area labels".
- A dashed outline where the certainty is unstated.
- Note markers.
- An extra "Events: N unplaced · M imprecise" line (PointPanel.scala:210-224).

**Remaining differences.**
- One glyph for every site and one for every event: the legend lists 17 site types with the same icon
  (N MapKey.scala:49-63). This is the most visible "does not look like master" item on the map.
- Pictures are triangles (N PointLayers.scala:104 vs M PointKinds.scala:331-350).
- No names on regional events, and none during playback.

**Try (every layer on, the Aegean around 1200 BCE).**
1. Compare the site icons (temple, fort) and the event icons (battle, eruption).
2. Open the legend. Same means: the same groups and the same distinct shapes.
3. Zoom out. Same means: comparable bubbles and colours.
4. Find a picture marker and compare its shape.
5. Turn on Boundaries and compare the area names.

## 5. Explore: filters

Covered by the first row of §0.

**Remaining differences.**
- A chosen place is not outlined on the map (master `.hd-place-pick`).
- No `text: "…"` fallback row, and no "(contested)" mark.
- No place chips on the map in the narrow layout.
- Number boxes instead of the year slider (`year-range`: 9 rules in M-css, 0 in N-css). See N explore/PlacePicker.scala:31-110.

**Try.**
1. Compare the panel from top to bottom, then "More filters ▾".
2. Type "Anatol" in Place and choose Anatolia. Master outlines it on the map and shows a chip in the field.
3. Type nonsense in Place. Master offers a `text:` row.
4. Published between: slider against boxes.
5. Fold with «. Same means: the rail shows the active count. Then Clear all.

## 6. Explore: timeline and histogram

**Master.**
- An overview strip and a detail strip with an axis and ticks, with a ramp-gradient curve (M TimelineView.scala:300-353, 603-643).
- "Zoom to period ▾", grouped by region, each row with years, where, and who defines it (M TimelineView.scala:700-750).
- An actions menu, Show all time, Fold.
- Play / Pause / Resume, a separate Stop, speed, and a year readout. Playing walks year by year inside the chosen span,
  and Stop shows the whole span again (M TimelinePlayback.scala:91-139; spec `web-ui.md:190`).

**Next.**
- Both strips with the ramp, the drag band, the hover dot, the lock note, the actions menu, speed and Fold
  (N explore/timeline/Timeline.scala:114-230, 265-385).
- Presets as a flat list, plus My periods (N explore/PeriodPresets.scala:40-80).

**Remaining differences.**
- Playback **slides and commits the filter's span** at each step (`shown.stepped(step, limits)` → `commit`,
  N Timeline.scala:313-325). There is no Pause or Resume, no year readout, and Stop does not bring the span back.
- The presets are not grouped by region and do not say where or who.
- No axis or ticks in the detail strip, and no error badge.

**Try.**
1. Same span in both tabs: compare the colours of the strips.
2. Open Zoom to period: compare the grouping and the row text.
3. Press Play, then Pause, then Stop. Master returns to the starting span.
4. Drag the handles, wheel-zoom the detail strip, then Show all time.
5. Actions → Lock the timeline: compare the lock note.

## 7. Explore: results, hover cards and popups

**Master.**
- Results: "On the map | Everywhere", Sort, a title box, and tabs Sources, Articles, Events, Places, Pictures with
  counts (M ResultsPanel.scala:75-200).
- Rows (M ResultsList.scala:324-366).
- "showing 1–20 of 285 sources · …" and "show 20 more (265 left)".
- **Every row opens its detail in the panel**: a rich preview card plus the place record (dates from, time periods,
  heritage designations, listed in; M ResultDetail.scala:53-145).
- Several findings at one spot open a pick list with Back and Zoom (M ResultsList.scala:167-235).
- Hovering a marker shows the rich preview card with picture and counts (M Preview.scala, M PlaceHover.scala).
- A site click filters by the place; an event click pins its card (M PointKinds.scala:204-214, 308-325).

**Next.**
- The same head and tabs (N explore/results/Sidebar.scala:82-105, 179-190, 280-293).
- Compact source rows close to master's (Sidebar.scala:432-500).
- A text-only detail card with "← Results", "Pin as window" and "New tab" (Sidebar.scala:108-165).
- An extra "List | By time | By region | Time × region" toolbar (Sidebar.scala:395-420).
- Hovering shows a title and one line (N explore/HoverCard.scala, PointPanel.scala:288-299).
- Any marker click opens one generic popup (PointPanel.scala:372-407).
- Pictures get master's MediaPopup and Lightbox (N explore/MediaPopup.scala:76-127).

**Remaining differences.**
- Event and place rows go to the event or place page (Sidebar.scala:657, 688). Picture rows do nothing
  (Sidebar.scala:712-724).
- The detail card has no picture and no place record (`place-record`: 4 rules in M-css, 0 in N-css).
- A site click does not filter; an event click does not pin; several findings do not open a list in the results.
- Hover cards are plain (`cite-tip-*`: 28 classes on master, 0 in N-css).
- The count line reads "N sources" and the button reads "More" (Sidebar.scala:855-861, 1008-1014).
- Article rows: no review badge, no tags, the summary not clipped, and an extra Open button (Sidebar.scala:616-636 vs
  M ArticlesTab.scala:57-92).

**Try.**
1. Compare the head and the tab counts.
2. Click a source row: compare the detail cards.
3. Events tab, click a row. Master stays in Explore; next leaves.
4. Places tab, click a row. Master shows dates from and heritage designations.
5. Pictures tab, click a row.
6. On the map, hover a site, click it, then click a bubble of three findings.

## 8. Library

**Master.**
- Sources · n / Articles · n tabs, Filters, and Add sources ▾.
- The range line, Sort, and Prev/Next.
- A sticky table with Title, byline and unread dot, Year, Status or Kind, and Period (M library/LibraryTable.scala:50-124).
- A 520 px reading pane with a sticky action bar and a serif title (M library/ReadingPane.scala).
- Shelves in the filter panel.

**Next.** A real port with master's class names (N library/LibraryPage.scala:139-200, N library/LibraryLists.scala:154-295,
N library/ReadingPane.scala:120-150, 271-283, N library/LibraryPage.scala:85-110). The source editor shares 11/14 of
master's classes, the merge review 54/68.

**Remaining differences.**
- No upload progress bar (M UploadView.scala:430-441; nothing like it in N library/UploadForm.scala).
- Each bookmark row carries a label field, Rename and Remove bookmark, where master had one ghost Remove
  (N library/MyLibrary.scala:483-501 vs M library/ShelfList.scala:168-177).
- The notes shelf uses next's confirmation widget.
- The upload and DOI forms are restyled under new class names (19/41 shared).

**Agreed:**
- The shelf, the item and the sort live in the address hash.
- Note drafts do not survive a reload.
- The phone and tablet breakpoints come from `/api/config`.

(Migration §6, M10 S6 and S11.)

**Try.**
1. Library › Sources. Same means: tabs with counts, Filters and Add sources, Sort, Prev/Next, four columns, unread
   dots.
2. Click a row. Same means: the pane on the right, a serif title, three action buttons, findings, and the three links
   with counts.
3. ↑/↓, then Enter.
4. Articles. Same means: "By kind, then title", and a Kind column.
5. My library › Bookmarks and Notes. Expect the rename forms on next.
6. Add sources › Upload with a large PDF. Expect no progress bar on next.

## 9. Research and articles

**Ported:**
- Overview (N automation/OverviewView.scala:32-112 vs M ResearchOverview.scala:391-425), except that "Agent managers,
  in detail" is not folded.
- State (N research/StateView.scala vs M ResearchState.scala).
- Decisions (N automation/DecisionsView.scala:66-140 vs M ApprovalsView.scala).
- AI models and limits (N automation/ModelsView.scala vs M ModelsView.scala).
- The `/source` and `/article` pages (server-rendered, `PagesOracleSuite`). Agreed differences there: migration §6
  rows "M10 S12" (the page script with the text width control and the marks) and the `/article` CSP row.

**Still re-made:**
- Link hover previews: next shows a title and text (N shell/Preview.scala:36-80, 257 lines) against master's
  1397-line card with thumbnail, status, chips, facts, places, pictures and links (M Preview.scala).
- The job page: a raw kind word and ISO times, without "In the lists" (N items/ItemPage.scala:58-93 vs M Pages.scala:276-296,
  M QueueView.scala:809-840).

**Try.**
1. Research › Overview. Same means: the state line, the agents card, Decisions and Goals side by side, Activity, and
   the managers. On next the managers are not folded.
2. State: the three cards and the Acquisitions table.
3. Hover a source link in the Library pane or the Overview. Expect a plain card on next.
4. Open a source page and an article page from Library: the text, the chips and the review state.
5. Decisions: kind and decided-by chips, tick two rows, "Approve selected (2)". Do not decide anything on the copy you
   want to keep comparing.

## 10. Goals, Backlog / To acquire, Worklog, Activity

**Goals.**
- The tree and legend are ported (N research/Research.scala:59-104).
- The goal page is ported: crumbs, question, state, Plan, What it produced, History (N research/Research.scala:105-450
  vs M GoalPage.scala:213-345).
- **Re-made:**
  - The "New research area" form: placeholder-only fields, no slug filled from the title, no tags, and no plan, seed,
    watch or ingest-cap options (N Research.scala:633-670 vs M GoalsView.scala:336-392).
  - The goal page has no "plan" button and no waiting-plan block (M GoalsView.scala:519-556).
- "n sources · on the map" links: fixed on WPS (a727dfb086).

**Backlog / To acquire.**
- Item layout ported: topic groups, checkbox, reason, goals, provenance (N research/Lists.scala:238-310 vs
  M QueueView.scala).
- Re-made:
  - The add and edit forms: placeholder-only, no topic suggestions (N Lists.scala:476-500 vs M QueueView.scala:564-646).
  - The bar adds Filter list and Filter by goal boxes and drops the icons.
- To acquire's Re-check all, Re-check now, Upload… and Link existing source… are **missing on next** and **ported on
  WPS** (5997b3dffc).
- The unseen dots are on WPS (50a2dae374).

**Activity.**
- Re-made:
  - Rows are a time, a paragraph and a toolbar, with no error line, no Cancel/Pause/Resume and no problem styling
    (N activity/Feed.scala:78-89 vs M ActivityView.scala:180-222). `activity-when`, `activity-main` and
    `activity-error` have 0 rules in N-css.
  - Ten chips without counts, and no "In detail:" line (N activity/Activity.scala:44-52).
- **Background jobs and Every background job show "The background jobs list is not available yet."**
  (N activity/Activity.scala:75-76). Master had a jobs list with state counts, a kind filter and progress
  (M JobsView.scala:205-330). The server operation exists now (`JobsOperations.Page`); only the view is missing.
- Agreed: Problems reads the structured log (migration §6, "M10 S9, interim").
- The Worklog is grouped by day, as on master.

**Try.**
1. Research › Goals: the tree and badges, then "New research area". Expect a smaller form on next.
2. Open a goal. Same means: crumbs, question, state, Plan, What it produced, History.
3. Backlog: groups, "show done", "add item".
4. To acquire: the actions on an item (missing on next until #823).
5. Activity: row shape, a running job's Cancel button, chip counts.
6. Activity › Background jobs. Expect the placeholder on next.

## 11. Runs, managers and approvals

**Ported:**
- The run page (`run-*` classes).
- The manager page: In flight, Items, Hints, Events (N automation/ManagerPage.scala).
- Decisions.
- Models.

**Re-made:**
- The runs list has counted state buttons and **one select of raw pipeline ids**, without master's started-how,
  manager, provider and model filters or the state tooltips (N automation/RunsView.scala:88-133 vs
  M RunsView.scala:381-420).
- The managers list is rows only (N automation/ManagersView.scala:27-117). Master's pane also had the autopilot and
  focus controls ("Set cap", "Let the focus choose again", "Keep this goal active") and the scheduler section
  (M ManagersView.scala:1217-1240).
- Next's scheduler panel exists (N automation/SchedulerView.scala), but `Automation.scheduler`
  (N automation/Automation.scala:39) has no caller. The Overview shows only its headline (OverviewView.scala:47).
- The manager page has no Sweeps section.
- The agent-state control is green in every mode, where master used orange for Pause and amber for Finish
  (N-css:5545 vs M-css:1746-1748).

**Try.**
1. Overview: click "Pause now" (on the copy only; agents are off there anyway). Same means: the selected segment turns
   orange.
2. Activity › Every agent run: compare the filter row.
3. Open a run. Same means: the header, facts, steps and trace.
4. Open a manager. Same means: In flight, Items, Hints, Events. Master also has Sweeps.

## 12. Settings, setup, About and Credits

**On next today: re-made.**
- Short section names (N shell/SettingsSection.scala:4-15).
- `/settings/finders` and `/settings/agents` in place of master's `/sources` and `/ai`.
- Every key under its setting name, no "Rarely needed" group, and no "Run the setup again".
- The setup wizard shares none of master's 26 `.setup*` classes.
- About is health plus "Acting as / Permissions" (N shell/Shell.scala:251-264).
- Credits is a plain list (N settings/Installation.scala:147-152).

**On WPS (#823): a real port.**
- Master's section names, addresses and lead lines.
- Master's card forms (`settings-card*`, WPS settings/Settings.scala:84-120).
- The environment-variable lock note (WPS settings/SettingControl.scala:76-80).
- Data › Maps regions and the start place.
- The setup step by step (WPS setup/Wizard.scala:70-353).
- About's section grid (WPS settings/Installation.scala:338-432).
- Credits with the base map and the data-sources table (WPS settings/Installation.scala:205-246).

**What WPS still leaves:**
- The first-run redirect (§1).
- Credits lacks the Pictures and Software parts.
- No coloured health dot in About.
- People and access is a static card.
- `.setup-calibre` and `.setup-results` have no rules: look at those two steps.

**Try (on a candidate with #823).**
1. Settings. Same means: the eight common sections, "Rarely needed" with four more, then "Run the setup again".
2. General: the theme card and "Where the map opens".
3. Where to look for sources: the cards and the save bar.
4. Advanced: a setting fixed by an environment variable says so.
5. Run the setup again. Same means: seven steps, "Step 1 of 7", Skip and Continue. Do not finish it on the copy if
   you want to keep comparing.
6. About and Credits: the section grid; four headings on master against two.

## 13. Themes

**Master.** Light, `[data-theme=dark]` and system-dark token blocks (M-css:9-79), a System → Light → Dark button
(M Theme.scala:62-74), and `theme.js` in every page head, which applies the choice before the first paint.

**Next.**
- The same three blocks with the same values (N-css:1713, 1764, 1815).
- The same button cycle (N shell/Theme.scala:15-63, N shell/TopBar.scala:69-102).
- The choice is kept in the server setting `histmersion.ui.theme`, because next keeps nothing in the browser. This
  is recorded as done in `rewrite/m10/missing-features.md` item 19.

**Out of date:** migration §6's row "M10 S12: the light and dark themes follow the system's `prefers-color-scheme`
… only" (proposed) no longer describes the code, and should be rewritten as "the toggle is a server setting".

**Remaining differences.**
- There is no head script: a chosen Light or Dark flashes the system theme on every reload (N
  `modules/server/src/main/resources/web/index.html` loads only `boot.js`).
- The `/source` and `/article` pages follow the system, not the choice.
- The button is hidden without `settings.read`, and does nothing without `settings.write`.
- The citation graph's edge colours changed: superseded/supersedes, compilation-of and review-of lost their own
  colours (WPS css:3593-3603). Four colour values are lost outright; the other missing token names are renames with
  master's values.

**Try.**
1. Click the theme button three times. Same means: System → Light → Dark → System, with the same icons.
2. Choose Dark and reload. Master shows no flash; next flashes on a light-system machine.
3. With Dark chosen, open a `/source` page. Master is dark; next follows the system.
4. Open a citation graph and compare the edge colours.

## 14. Phone and tablet layout

Next has master's mobile bar (filters with a badge, search, the period, the map tools), the edge-swipe drawers, the
scrim and the results sheet (N layout/MobileChrome.scala:41-135, layout/Drawer.scala, layout/Sheet.scala;
N-css:4930-5000).

**Agreed (migration §6, M10 S11):**
- The sheet height is in the hash.
- The breakpoints come from `/api/config`, Library included.
- The swipe and sheet thresholds are CSS tokens.
- `PageWidth` is now the layout, and the text width control is on the reading pages.

**Remaining differences.**
- The empty decisions pill (§1).
- The whole brand is hidden on phones, where master kept the H mark (N-css:4941).
- Search is hidden on tablets too, where master kept it on Library and Research (N-css:4945).
- No has-news dot on the map-tools button.

**Try (browser device mode, about 390 px and about 820 px).**
1. Phone, Explore: the top bar, then the mobile bar.
2. Swipe in from each edge, then tap the scrim.
3. Drag the sheet through peek, half and full.
4. Phone, Research: the side menu as a scrolling row, and the decisions pill.
5. Tablet, Library: the top search (master) against none (next).

## 15. Agreed intentional differences (do not report these)

From `rewrite/migration.md` §6 and `rewrite/design/web.md`:

1. Page state lives in the address hash, not `localStorage`:
   - map preferences and camera (M10 S3);
   - the timeline's fold and the results width, kept until a reload (M10 S5);
   - Library's shelf, item and sort (M10 S6);
   - list goals and items (M10 S8);
   - the sheet height (M10 S11, proposed).
2. Note drafts survive moving around the page but not a reload (M10 S6; proposed, your decision).
3. Activity's Everything and Problems views read the structured log (M10 S9, interim).
4. Area labels on the map are a MapLibre symbol layer (M10 S3), and markers are drawn on the canvas
   (`design/web.md` §5). So master's DOM badges (`hd-badge`, `hd-key`, `icon-select`) have no class on next; what
   should match is the look.
5. Breakpoints come from `/api/config`, the swipe thresholds are CSS tokens, and `PageWidth` is now the layout
   (M10 S11).
6. "Server unreachable" is one alert at the top of the shell (M10 S12).
7. The `/source` and `/article` pages have the page script for the text width and the search marks, without master's
   top bar and previews on those pages (M10 S12), and the `/article` CSP row.
8. The theme toggle is a server setting shared by every browser (see §13 for the stale row).
9. The page holds no API key in the browser. It opens a session cookie, so on the candidate you paste its owner key
   once (G106).
10. The Muted base map's tiles and the place-search minimum of 3 letters are settings (`ui.tiles-muted`,
    `ui.place-search-letters`). On next, Explore's Places tab searches from the third letter.
11. Every "M9 S8/S10/S11/S13" row about settings, limits and system roles changes no screen beyond the Settings
    page's added keys.

## 16. Starting the two tabs side by side

The live install stays read-only. The candidate runs on a restored copy on the test cluster (127.0.0.1:55473) with
the `session` profile: agents, generation, runtime and the scheduler are off, the converter is unreachable, and the
stores are APFS clones. Run from the coordinator's checkout of `next` (`CHECKOUT`, a worktree with #823 merged). The
commands come from `rewrite/m12/runbook.md` §2–§4 and `scripts/dev/m12/README.md`.

```bash
CHECKOUT=~/Workspaces/GitHub/histmersion/.claude/worktrees/<next-worktree>
cd "$CHECKOUT"
LIVE="$HOME/Library/Application Support/Histmersion"
PG="$HOME/Applications/Histmersion/pg/bin"                     # client tools only (psql, pg_restore)

# 0. Space and memory (runbook §2.1): 40 GiB free, free memory above 25 %; the test cluster is up
df -g "$HOME" | awk 'NR==2 {print $4 " GiB free"}'
memory_pressure | tail -1
"$PG/pg_isready" -h 127.0.0.1 -p 55473

# 1. The candidate (runbook §3.1). The JVM release needs no native image; it is built on the owner's Mac when the
#    machine is free (HISTMERSION_NATIVE_HOST=owner-mac, JAVA_HOME at the pinned GraalVM, SLOTH_JAR, a clean checkout)
REF=$(git rev-parse --short=10 HEAD)
bash scripts/bundle/release-local.sh "$REF" --jvm-only --lock .claude/notes/native-build.lock
ARCHIVE="target/release/$REF/histmersion-$REF-macos-arm64-jvm.tar.gz"
(cd "$(dirname "$ARCHIVE")" && shasum -a 256 -c SHA256SUMS)
CAND="$CHECKOUT/target/m12/candidate-$REF"; mkdir -p "$CAND"
tar -xf "$ARCHIVE" -C "$CAND" --strip-components 1
"$CAND/bin/histmersion-server" --self-check

# 2. A fresh copy of the newest nightly backup (runbook §2; about 6 min, 18 GB)
DUMP=$(ls -t "$LIVE/backups"/histmersion-*.dump | head -1)
DB=sbs_$(date +%Y%m%d)_test
bash scripts/dev/m12/candidate.sh restore --name "$DB" --backup "$DUMP" --pg-bin "$PG"

# 3. The candidate on http://localhost:18800, session profile (runbook §3.3–§3.4; data checks, the span correction
#    and the first start's migrations are done by the script)
bash scripts/dev/m12/candidate.sh start --name "$DB" --profile session \
  --server "$CAND/bin/histmersion-server" --config "$HOME/.config/histmersion/histmersion.conf" \
  --clone-from "$LIVE" --pg-bin "$PG" --java-home "$JAVA_HOME"
cat "target/m12/$DB/candidate/owner.key"                       # paste once into the candidate's key box

# 4. The live app is unchanged (runbook §3.6), before and after the session
launchctl print "gui/$(id -u)/com.histmersion.server" | grep -E '^\s*(state|pid) ='
curl -fsS http://127.0.0.1:8000/api/health
```

Then open the two tabs in one browser window, side by side:
- **live (master):** `http://127.0.0.1:8000`
- **candidate (next):** `http://localhost:18800`

They are different origins, so they never share cookies. The candidate shows the data as of the backup's time. To
open the candidate from another device, add `--remote 100.64.0.1` to `start` (runbook §3.4a); the tailnet URL is
printed.

Notes:
- **The 2026-12-28 copy.** `s2_20261228_test` still exists. It was migrated to V120, and next is now at V123, so the
  runbook's rule ("drop and restore only if the new candidate's migrations differ") calls for a fresh copy. Drop the
  old one first:

  ```bash
  bash scripts/dev/m12/candidate.sh drop --name s2_20261228_test --pg-bin "$PG"
  ```

  On 2026-12-31 the volume had 69 GiB free, enough for one copy with the 40 GiB reserve.
- **Comparing the same state.** The live tab shows today's data, the candidate the backup's. For a closer comparison,
  take a fresh backup with the live app's own `histmersion backup` first (runbook §4.1; 8.7 GB more) and restore that.
- **Afterwards** (runbook §3.7, §2.5):

  ```bash
  bash scripts/dev/m12/candidate.sh stop --name "$DB"
  bash scripts/dev/m12/candidate.sh drop --name "$DB" --pg-bin "$PG"
  ```

  Then remove `$CAND`.

## 17. Every remaining difference I am confident of

Severity:
- **block:** blocks the switch.
- **soon:** should fix soon.
- **cosm.:** cosmetic.

"WPS" means fixed on PR #823's branch, which has not landed.

| # | area | difference | evidence (next / master) | severity |
|---|---|---|---|---|
| 1 | Activity | Background jobs and Every background job are a placeholder; no way to watch OCR or ingest jobs in the page | N activity/Activity.scala:75-76 / M JobsView.scala:205-330 | block |
| 2 | Settings, About, Credits, setup | re-made on next; ported on WPS | N shell/SettingsSection.scala:4-15, N setup/Wizard.scala / WPS settings/*, WPS setup/Wizard.scala:70-353 | block until #823 lands |
| 3 | To acquire | no Re-check all, Re-check now, Upload… or Link existing source… (WPS 5997b3dffc) | N research/Lists.scala / M QueueView.scala:441-512, 764-773 | block until #823 lands |
| 4 | Explore results | event and place rows leave Explore; picture rows do nothing (against the spec) | N explore/results/Sidebar.scala:657, 688, 712-724 / M EventsTab.scala:88-95, M MapLists.scala:92-111; spec web-ui.md:214 | block |
| 5 | Explore map | a marker click opens one generic popup: a site does not filter by its place, an event does not pin its card, several findings do not list in the results | N explore/PointPanel.scala:372-407 / M PointKinds.scala:107-111, 204-214, 308-325; spec web-ui.md:67-68 | block |
| 6 | Explore map | one glyph for all sites and one for all events; pictures drawn as triangles | N explore/PointLayers.scala:98-104, N explore/MapKey.scala:49-63 / M PointKinds.scala:31-405, M MapKey.scala:25-60 | soon |
| 7 | previews | hover cards (map and links) are title plus text, not master's preview cards | N shell/Preview.scala:36-80, N explore/HoverCard.scala / M Preview.scala, M PlaceHover.scala | soon |
| 8 | Explore results | detail card text only: no picture, no place record | N Sidebar.scala:108-165 / M ResultDetail.scala:53-145 | soon |
| 9 | timeline | playback commits a sliding span; no Pause or Resume, no year readout, Stop does not restore the span | N explore/timeline/Timeline.scala:313-325 / M TimelinePlayback.scala:91-139; spec web-ui.md:190 | soon |
| 10 | timeline | Zoom to period not grouped by region; no where or who | N explore/PeriodPresets.scala:40-80 / M TimelineView.scala:700-750 | soon |
| 11 | filters | the chosen place is not outlined on the map; no `text:` fallback, no "(contested)", no place chips on the map | N explore/PlacePicker.scala:31-110 / M PlacesInput.scala:358-500, 586-612 | soon |
| 12 | layers | event kind only natural or human; no icon choices or tier hints | N explore/PointPanel.scala:120-160 / M LayerFilters.scala | soon |
| 13 | layers | provider and licence choices show raw keys | N PointPanel.scala:131-142, 490-494 / M ViewportToggle.scala:79-93 | soon |
| 14 | map | no names on regional events or during playback | N explore/PointCloud.scala / M MapLabels.scala:300-320 | soon |
| 15 | base map | no "not downloaded" labels; online maps not hidden in local-only mode | N ExplorePage.scala:447-449 / M BaseMaps.scala:43-52 | soon |
| 16 | base map | no terrain notice and no no-GPU notice in the map foot | N explore/MapFoot.scala / M BaseMaps.scala:54-71, 232-300 | soon |
| 17 | Explore results | count line "N sources" and "More", not "showing 1–20 of …" and "show 20 more (n left)" | N Sidebar.scala:855-861, 1008-1014 / M ResultsPaging.scala | soon |
| 18 | Explore results | article rows lack the review badge and tags, the summary is not clipped, and there is an extra Open button | N Sidebar.scala:616-636 / M ArticlesTab.scala:57-92 | soon |
| 19 | Activity | rows re-made: no error line, no Cancel/Pause/Resume, no problem styling | N activity/Feed.scala:78-89 / M ActivityView.scala:180-222 | soon |
| 20 | Activity | chips without counts; no "In detail:" line or "← The whole activity list" | N activity/Activity.scala:44-52 / M ActivityView.scala:286-350 | soon |
| 21 | job page | raw kind and ISO times; no "In the lists" | N items/ItemPage.scala:58-93 / M Pages.scala:276-296 | soon |
| 22 | Goals | "New research area" form re-made: no plan, seed or watch options, no slug from the title, no tags | N research/Research.scala:633-670 / M GoalsView.scala:336-392 | soon |
| 23 | Goals | no "plan" button and no waiting-plan block | N Research.scala:563-630 / M GoalsView.scala:519-556 | soon |
| 24 | Goals | "n sources" without the "on the map" links (WPS a727dfb086) | N Research.scala:420-424 / M GoalPage.scala:473-495 | soon (WPS) |
| 25 | Backlog, To acquire | add and edit forms re-made: placeholders, no labels, no topic suggestions | N research/Lists.scala:476-500 / M QueueView.scala:564-646 | soon |
| 26 | navigation | has-news counts only on Decisions (WPS adds Backlog and To acquire; Goals and Activity still missing) | N automation/SideCount.scala:24, WPS shell/Notices.scala:53-58 / M Pages.scala:160-178 | soon |
| 27 | header | decisions pill always shown, with other wording | N automation/TopPills.scala:77-80 / M TopBar.scala:144-162 | soon |
| 28 | phone | decisions pill is an empty box | N-css:6497 / M-css:1167, 1177 | soon |
| 29 | header | agents pill has no hollow "paused" ring | N TopPills.scala:41 / M TopBar.scala:128-140 | soon |
| 30 | first run | no redirect to the setup (`setupDue` unread, false on WPS) | WPS Composition.scala:875 / M App.scala:78-79 | soon |
| 31 | automation | scheduler panel built but never shown; no focus-cap or goal-focus controls | N automation/Automation.scala:39 (no caller), N OverviewView.scala:47 / M ManagersView.scala:1217-1240 | soon |
| 32 | runs | one select of raw pipeline ids; no started-how, manager, provider or model filters; no state tooltips | N automation/RunsView.scala:88-133 / M RunsView.scala:381-420 | soon |
| 33 | managers | manager page has no Sweeps section | N automation/ManagerPage.scala / M ManagersView.scala:1381-1480 | soon |
| 34 | themes | chosen theme flashes the system's on reload (no head script) | N server web/index.html / master web/theme.js | soon |
| 35 | themes | `/source` and `/article` follow the system, not the choice | N pages/ReadingPage.scala / master theme.js on every page | soon |
| 36 | themes | toggle hidden without `settings.read`, inert without `settings.write` | N shell/TopBar.scala:69-102 / M Theme.scala:62-74 | soon |
| 37 | Library | no upload progress bar | N library/UploadForm.scala / M UploadView.scala:430-441 | soon |
| 38 | Library | bookmark rows carry a label field, Rename and Remove bookmark | N library/MyLibrary.scala:483-501 / M library/ShelfList.scala:168-177 | soon |
| 39 | filters | Published between is two number boxes, not the slider | N FiltersPanel.scala:207-240 / M FilterBar.scala (`year-range`) | cosm. |
| 40 | timeline | no axis or ticks in the detail strip; no error badge | N Timeline.scala / M TimelineView.scala:603-643 | cosm. |
| 41 | Explore results | extra "List / By time / By region / Time × region" toolbar | N Sidebar.scala:395-420 | cosm. |
| 42 | layers | extra Source kind and Picture kind choices | N PointLayers.scala:107-111 | cosm. |
| 43 | map | extra "Events: N unplaced · M imprecise" line | N PointPanel.scala:210-224 | cosm. |
| 44 | Library | notes shelf uses next's confirmation; upload and DOI forms under new class names | N MyLibrary.scala:503-514, N-css:342-430 / M ShelfList.scala:178-195 | cosm. |
| 45 | Backlog | extra Filter list and Filter by goal boxes; toggles without icons | N Lists.scala:181-182 / M QueueView.scala:472-496 | cosm. |
| 46 | Goals | tree rows open the page, not a window; extra "Open window" button | N Research.scala:72-77, 476-482 | cosm. |
| 47 | Research | "Agent managers, in detail" not folded | N OverviewView.scala:100-105 / M ResearchOverview.scala:418-422 | cosm. |
| 48 | automation | agent-state control green in every mode; no Refresh buttons (polling instead) | N-css:5545 / M-css:1746-1748 | cosm. |
| 49 | navigation | no Research side note; Decisions and Models listed with agents off; overview at `/research/overview` | N shell/Shell.scala / M Pages.scala:167-177 | cosm. |
| 50 | page | no favicon | N server web/index.html / master index.html:7 | cosm. |
| 51 | Credits, About (WPS) | no Pictures or Software parts; no coloured health dot | WPS settings/Installation.scala:205-246, 338-432 / M CreditsView.scala:12-50, M-css:1394-1396 | cosm. |
| 52 | setup (WPS) | `.setup-calibre` and `.setup-results` have no rules | WPS N-css / M-css | cosm. |
| 53 | phone, tablet | brand fully hidden on phones; search hidden on tablets; no dot on map tools | N-css:4941, 4945 / M-css:1150-1240 | cosm. |
| 54 | graph | four edge colours lost (superseded, supersedes, compilation-of, review-of) | WPS css:3593-3603 / M-css:9-31 | cosm. |

Totals:
- **Block: 5.** Two of them (#2, #3) are cleared by #823 landing.
- **Should fix soon: 33.**
- **Cosmetic: 16.**

Honest summary: Library, the Research overview, State, Decisions, Models, the run, manager and goal pages, the merge
review, the source editor, the top bar, the themes' tokens and, on #823, Settings and the setup are **ported**.
Explore is ported in its frame but **re-made in its interactions**: clicks, hovers, the detail card and playback. The
**still re-made** views are the jobs list (absent), Activity's rows, the link previews, the job page, the runs and
managers lists, and the goal and work-list forms.

### 17.1 State of each row on `explore-polish` + `ui-diffs` (2027-01-02)

Checked against the tree, not only the commit subjects. "Closed" names the commit that made next match master (or the
agreed change); the evidence is the commit and the file it touched.

| # | state | evidence |
|---|---|---|
| 1 | closed | e806a0a85c: Background jobs is the merged feed narrowed to jobs, Every background job is master's jobs view (activity/JobList.scala) |
| 2 | closed | #823 landed: ac41c97ba9 (Settings screens), f32912d639 (setup page) |
| 3 | closed | 6e5bb2d3c8: Re-check all, Re-check now, Upload…, Link existing source… (research/Lists.scala:347-430) |
| 4 | closed | d5a75acb99: event and place rows show their detail in the results, a picture row opens its popup; browser proof c9389a952d (test/explore-clicks.test.mjs) |
| 5 | closed | 7eee80bd71: a site toggles its place and shows it, an event pins its card, a bubble lists its points in the results; c9389a952d |
| 6 | closed | e095088456: each site type, event kind and picture with master's icon, and the legend with them |
| 7 | closed | 62983c59f6 (link hover and detail cards), 4ca100514f (marker hover cards) |
| 8 | closed | 62983c59f6: the detail card carries the picture with its credit and the place's record |
| 9 | closed | 4f52dfcc96: Play/Pause/Resume, year readout, Stop shows the whole span again (timeline/Timeline.scala:284-320) |
| 10 | closed | 457f4c1837: presets grouped by region, with where and who |
| 11 | closed | 6a3aaae6ee (outline, `text:` fallback, "(contested)", narrow-layout chips as on master), ad95a70851 (zoom to the chosen places) |
| 12 | closed | 854881cb58: event kinds by group with icons, tier hints |
| 13 | closed | 854881cb58: providers and licences under their titles |
| 14 | closed | 4ca100514f named events during playback; 0707dd5133: a regional event fades over `ui.events.regional-fade-seconds` (was the local fade) and its name is set apart (capitals, spaced, centred) as master's `.hd-event--regional` name was |
| 15 | closed | bf66f739e9: "— not downloaded" / "— needs the full download", online maps hidden in local-only mode |
| 16 | closed | bf66f739e9: terrain notice with Why?, missing and trimmed map notices in the map foot |
| 17 | closed | 490456b81d: "showing 1–20 of N sources", "show 20 more (n left)" |
| 18 | closed | 490456b81d: review badge, tags, clipped summary, no Open button |
| 19 | closed | 35177ddedd (row words, error line, run controls), a111c36574 (job controls in rows) |
| 20 | closed | a111c36574: six chips with counts, "In detail:" line |
| 21 | closed | b6a70a33d3: the job page is its jobs-list row under the kind in words; 5a8c45a3d0 "In the lists" |
| 22 | closed | 89fe51ae5e: master's New research area form over CreateArea |
| 23 | closed | 399efabb5e (plan button), 959d93bfad (waiting-plan block) |
| 24 | closed | 3959935b1d: "n sources" with "on the map" (research/Research.scala:479) |
| 25 | closed | 17499e4de2: labels and topic suggestions |
| 26 | closed | 220d968651: counts on Decisions, Backlog and To acquire, the news dot on Goals and Activity |
| 27 | closed | 3a69f4be77 |
| 28 | closed | 3a69f4be77 |
| 29 | closed | 3a69f4be77 |
| 30 | closed | 3a69f4be77: a due setup opens once |
| 31 | closed | 0d996fcae9: scheduler panel mounted, focus cap and pin/unpin |
| 32 | closed | 0362867d65 (started-how, manager, provider, model, state tooltips), 0ad46df260 (goal, target, dates) |
| 33 | closed | 0362867d65: the manager page's Sweeps |
| 34 | closed | c09cd88bbc: the server writes `data-theme` into index.html |
| 35 | closed | c09cd88bbc: `/source` and `/article` carry the chosen theme |
| 36 | closed | 3a69f4be77 |
| 37 | closed | 05cd6b5a09: master's upload progress bar ("uploading n%"), from the request's upload progress (web-kernel Fetcher.sendWatched over XMLHttpRequest, Request.sent) |
| 38 | closed | 1ca10333e6: one Remove button |
| 39 | closed | 0d9747e0d7: the two-handled slider over a configured range |
| 40 | closed | 457f4c1837: axis, minor ticks, "counts unavailable" badge |
| 41 | closed | 854881cb58: toolbar removed |
| 42 | closed | 854881cb58: extra kinds removed |
| 43 | closed | 854881cb58: extra line removed |
| 44 | open, proposed as agreed | the note's Delete uses next's in-page Confirmation (the one confirm look, no browser dialog) with master's question; the upload and DOI forms' class names differ but nothing shows it |
| 45 | closed | 1ca10333e6 |
| 46 | closed | 3a69f4be77 |
| 47 | closed | 3a69f4be77 |
| 48 | closed | 3a69f4be77 |
| 49 | closed | 3a69f4be77 |
| 50 | closed | b1b235009b |
| 51 | closed | 1ca10333e6 |
| 52 | closed | the setup's classes come from the stylesheet (the `Class` vocabulary is generated from it), so no class can be unstyled; the Calibre and summary steps use `setup-text`, `setup-field`, `setup-summary` |
| 53 | closed | 3a69f4be77 |
| 54 | closed | 6e31e760f2 |

Left: #44 only, a wording-level choice for the owner.
