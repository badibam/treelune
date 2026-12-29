# User interface

A guide to the UI patterns and components, to keep things consistent and simple.

## Hybrid architecture

**Layouts**: native Compose (Row, Column, Box, Spacer)
**Visuals**: UI.* components (Button, Text, Card, FormField)
**Business**: specialised components (ZoneCard, ToolCard)

### Standard layout
A Column with fillMaxWidth, vertical padding `UI.Space.L` and automatic spacing between elements. A screen sets no margin on the sides: the edge margin (`UI.Space.EDGE`, the smallest the theme allows: in retro what is left of the width once the page is cut in whole cells, 8 dp and more elsewhere) is given once by `MainScreen` around the place shown, and it is also that of a floating window (`FloatingDialog`).

### Spacings
A screen never writes a spacing in dp: it names it, `UI.Space.XS`, `S`, `M`, `L`, `XL` or `EDGE`, and the theme gives its size (`ThemeContract.spacing`) — 4, 8, 12, 16 and 24 dp for the default theme, whole cells for the retro theme. Spacings are the arguments of `padding()`, `Arrangement.spacedBy()` and `PaddingValues()`, the height or width of a `Spacer`, and a `spacing =` argument; `scripts/check_spacing.py` refuses a dp in these places, outside the themes' code. A size (of an icon, of a block) is not a spacing.

### Interface sounds
A `UI.*` component sends a signal of the closed list `UISignal` (confirm, enter, back, open, close, check, step, end of list, refusal); the theme says which sound answers it (`ThemeContract.sound`, null for silence) and `UISounds` plays it on a single track, if the setting "Interface sounds" (category `ui`) is on. A screen never plays a sound itself. A disabled element still receives the touch, for the refusal sound alone. The end of a list is heard at the root of each window (`Modifier.scrollEndSound()`), never list by list: a new dialog window made by hand sets it at its root.

### Scroll required for every container
**Rule**: all content containers (screens, dialogs, forms) MUST have a vertical scroll on their main Column.

**Applies to**: MainScreen, ZoneScreen, CreateZoneScreen, Settings, configuration dialogs, multi-section forms, etc.

**Required pattern**:
```kotlin
Column(
    modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(vertical = UI.Space.L),
    verticalArrangement = Arrangement.spacedBy(UI.Space.L)
) {
    // Scrollable content
}
```

**Imports required**:
```kotlin
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
```

**Rationale**: the scroll guarantees that all the content stays reachable on every device, whatever the screen's size, the amount of content shown, or the presence of the keyboard. With the keyboard open, the window shrinks to what it leaves (`adjustResize`, on the activity): a page scrolls down to its bottom above it. What stays fixed at the bottom of the screen would rise with it, so it disappears while it is open (`keyboardOpen()`): the Guide's band, the conversation button.

**Exceptions**: only containers with LazyColumn/LazyRow (which have their own native scroll) are exempt.

### Page headers
UI.PageHeader supports a title (two lines at most, the second for a long one alone), an optional subtitle (on the page of a brick — a tool, its config, a variable, a Task, a routine, a readout, an API, an identity — the type of the thing, a tool's followed by its description, `ToolTypeContract.pageSubtitle`), an icon or the app's mark (`appMark`, the home screen alone: the launcher icon drawn by the theme, `LauncherMark` or its pixels), and, in a bar above, left/right buttons with predefined actions, with under it, on a line of its own, the breadcrumb in a place of the stack. A left BACK button also gives its action to the phone's Back key; without it, the key removes the place from the stack (`MainScreen`), and a form that must ask first sets its own `BackHandler`. The home screen asks for confirmation before closing the app.

## General conventions

### Language
- Comments and debug: English
- Variable/function names: English
- User messages: through the strings system (s.shared/s.tool), English in the default resources and French in the `-fr` files (`docs/reference.md`)

## Simplified text system

### UI.Text - 4 parameters at most
Takes text, type (TITLE, SUBTITLE, HEADING, BODY, STRONG, CAPTION, LABEL, ERROR, WARNING), fillMaxWidth and an optional textAlign. STRONG is running text that must stand out from its neighbours (an unread message): bold in the default theme. The titles rank TITLE (a screen's), SUBTITLE (a section of a screen, a card's), then HEADING, which names a tile or a section of tiles (the name of a tool, a zone, a group), one step above running text: a theme may draw two of them at one size, never one below the next. In a config, three levels, each with one style across the app: a section is a frame with its title in SUBTITLE, whether the config form draws it or a screen written by hand (never a LABEL over a group of settings); a setting is its name as a field's (LABEL), a setting that opens a page of its own included (« Couleur de l'icône »); a help is a CAPTION under its setting.

### Separating layout and content
**Principle**: UI.Text for rendering, Box+Modifier for layout and interactions.
- Weight pattern with a Box wrapper to share space
- Padding pattern with a Box for spacing
- Clickable pattern with a Box for interactions

### Standard Row pattern
A Row with fillMaxWidth, vertical padding `UI.Space.XS`, spacing `UI.Space.S` between columns.
- Columns with weight + Box for precise alignment
- **Use**: tables, lists with actions, multi-column forms

## Buttons and actions

### Two kinds of buttons

**UI.Button** - generic and flexible, with type (PRIMARY/SECONDARY/DEFAULT), size (XS to XXL), state and custom content.

**UI.ActionButton** - standardised actions with a predefined action, display (ICON/LABEL), size and optional confirmation. In ICON, the button shows the Lucide icon the action holds (`ButtonAction.iconName`), drawn by the theme. `active` shows it lit as long as what it opens lasts (a group's edit mode), drawn by the theme (the default theme: a solid background of the primary colour). The default theme draws an icon button without a background, the icon in its type's colour, and the primary button as a frame of the primary colour.

**UI.FloatingButton** - a button laid above the content (the chat, on the home screen), on a background of its own, so that what scrolls below does not show through.

### Actions available
- **Main**: SAVE, CREATE, UPDATE, DELETE, CANCEL, CONFIRM
- **Navigation**: BACK, UP, DOWN
- **Utilities**: ADD, EDIT, CONFIGURE, REFRESH, SELECT

### Visual hierarchy
- **PRIMARY** (green): critical actions - SAVE, CREATE, CONFIRM, ADD, CONFIGURE, SELECT, EDIT, UPDATE
- **DEFAULT** (grey): neutral navigation - CANCEL, BACK, REFRESH, UP, DOWN
- **SECONDARY** (red): destructive actions - DELETE only

### Automatic confirmation
UI.ActionButton supports requireConfirmation with a customisable message.

**UI.ConfirmDialog** - a modal confirmation dialog with title, message, optional confirmText/cancelText, onConfirm and onDismiss.

**FloatingDialog** - the window where a theme lays its dialog frame (`UI.Dialog`): it covers the screen, centres the frame in what the bars and the keyboard leave, at the margin the theme gives, and handles the keyboard itself (Android does nothing about it): the frame shrinks above, the field's scrolling keeps the cursor in view. A touch around the frame closes it.

## Text fields and input

### FieldType extensions
- **TEXT** (60 chars): names, identifiers, labels
- **TEXT_MEDIUM** (250 chars): short descriptions
- **TEXT_LONG** (1500 chars): substantial text content
- **TEXT_UNLIMITED**: long content without a limit (journals, etc.)
- **NUMERIC**: numeric keyboard
- **EMAIL**: email keyboard, no autocorrect
- **PASSWORD**: masked, no autocorrect
- **SEARCH**: autocorrect + magnifier action

### Limits defined (FieldLimits.kt)
The following constants are referenced in the JSON schemas:
- `SHORT_LENGTH = 60`: FieldType.TEXT
- `MEDIUM_LENGTH = 250`: FieldType.TEXT_MEDIUM
- `LONG_LENGTH = 1500`: FieldType.TEXT_LONG
- `UNLIMITED_LENGTH = Int.MAX_VALUE`: FieldType.TEXT_UNLIMITED

### Schema/UI consistency - CRITICAL RULE

**Principle**: the UI limit (FieldType) MUST match the schema's limit (maxLength). A field never refuses what is typed or pasted: `UI.FormField` keeps the text too long, shows its count under the field from 80 % of the limit (`FieldInput.COUNT_FROM`), puts the field in error beyond it, and it is the check of what is stored (the schema, the service) that refuses, saying so.

**Use cases**:
- **Written content** (Journal, note): `TEXT_UNLIMITED` UI + no maxLength in the schema
- **Content of a Message** (a notification): `TEXT_LONG` UI + `maxLength: LONG_LENGTH` in the schema
- **Instruction** (a Session's step): `TEXT_LONG`
- **Names/labels**: `TEXT` UI + `maxLength: SHORT_LENGTH` in the schema
- **Descriptions**: `TEXT_MEDIUM` UI + `maxLength: MEDIUM_LENGTH` in the schema
- **The user's text field**: unlimited by default, or the length they choose

**FORBIDDEN**: a UI limit more restrictive than the schema (e.g. TEXT_MEDIUM for a LONG_LENGTH schema).

### Long texts

A long text (TEXT of length LONG or UNLIMITED, `TextLength.formatted`) is written in the app's small Markdown (`core/markup/Markup.kt`): headings `#` to `###`, lists `- ` or `* `, numbered lists `1. ` (numbered by their place on display, whatever the digit typed), `**bold**`, `*italic*`, `||hidden||` (a passage hidden until touched, a second touch hiding it again), `{icon:name}` (an icon of the vocabulary, anywhere in a line, in the text's size and ink; an unknown name stays as typed). The text stored is the one typed, nothing else; the schema the AI reads marks it `text with markup` (`FieldValueSchema.MARKUP`).

- Input (`UI.FormField`, `MarkupEditing`): a line break after a list item starts the next, on an empty item it removes its mark; two buttons at the end of the label's line, list and numbered list (`ThemeContract.LabelLine`), set or remove the mark on each line the selection touches; Bold, Italic and Hide in the bar of a selected text.
- Reading: `MarkupText`, drawn by each theme through `MarkedText`, which hides a passage the theme's way (`ThemeContract.hiddenPassage`: a blur by default, a band of ink in Retro and E-ink) and sets the icons, drawn by the theme; the same reader for the Guide, a tool's usage, an identity and the user's texts; the icon `{name}` at the head of a list line is read only in the app's texts (`icons = true`).
- Abridged (a tile, a cell, a line of fields): `Markup.plain`, one line without marks, through `formatValue`, a hidden passage as « ••• » and no icon, as in a notification (`Markup.unmarked`); an entry copied keeps its marks (`describeValue`).

### Smart autocorrection
- **TEXT**: Words + autocorrect
- **TEXT_MEDIUM/LONG/UNLIMITED**: Sentences + autocorrect
- **EMAIL/PASSWORD**: no autocorrect (security)
- **NUMERIC**: numeric keyboard only
- **SEARCH**: Words + magnifier action

## Forms and validation

### Automatic error toast
A LaunchedEffect pattern to show and reset the error messages automatically.

### Validation before sending (dialogs)
**Pattern**: validation before sending to the service through SchemaValidator. A validationResult state, a validateForm() function, used in onConfirm with an isValid check.

### Leaving a window without saving
A touch beside a window, or back, asks before closing it when something was entered in it (`DialogEdits`): the inputs of `UI` (a text, a switch, a choice, a slider, a date) mark the window they stand in, without its content doing anything; a window opened from it marks it when it closes other than by leaving it, what it gave being entered there. Its own Cancel button closes at once, and so do a choice, a message and a deletion (`SELECTION`, `INFO`, `DANGER`), which hold nothing entered.

### Form components

**UI.FormField** - a standard field with label, value, onChange, fieldType, required, state, readonly and an optional onClick. The theme has only one text field, which receives a `TextFieldValue` (the text, its selection, its composition): the form over a string keeps the cursor itself, the form over a `TextFieldValue` leaves it to the caller, to insert where it stands (the formula editor).

**Copy and select** - a text one reads, whether from the user, the AI or the app, read-only and outside an area that reacts to a touch or a long press, is selectable (`UI.Text(selectable = true)`, `UI.Selectable` for a block). Selectable as a matter of course: a page's title and description (`UI.PageHeader`), the Guide's texts (`MarkupText`), an error and a warning (`TextType.ERROR`, `WARNING`), an entry's fields in `FieldsLayout.EXPANDED`. Never a button's label, a tile's title or a field's label. Where the long press already serves, the whole object is copied through `UI.copy`: a conversation bubble by long press (what it shows, in words), a note by "Copy" in its menu, a List item by long press (its name, then its fields), a Journal entry and the bug report by a `ButtonAction.COPY` button. A selected text, to read or in a field, shows the theme's bar and not Android's (`SelectionMenu`, set by `UI.Selectable` and `UI.FormField`; `ThemeContract.SelectionBar`): copy, paste, cut, select all in the app's language, and the actions of other apps; what Android offers for the text itself (call a number, open a link), Compose keeps for its own bar.

**UI.FormSelection** - selections with label, options, selected, onSelect and required. A single-answer CHOICE field with more than 30 options (the time zones, the languages) has a search above its list, which narrows it to what contains the text typed (`FieldInputRenderer`).

**UI.SectionedSelection** - the same selection laid out in sections, each one's title drawn without being chosen, an option chosen by its position; each option can have the icon of a zone or a tool in its colour (`OptionIcon`), drawn before it and before the chosen value (`ZoneChoice`).

**UI.BooleanField** - yes/no as two buttons. An answer (`Boolean?`) starts with no button chosen and is emptied if optional; a state (`Boolean`) always has a button chosen and is never emptied: "On" / "Off" by default, as compact buttons laid beside what they switch (a routine); with its own labels, it is a choice between two modes, across the whole width. A list where several items are checked is made of `UI.Checkbox`.

**UI.Switch, UI.Tabs** - a setting that takes effect as soon as it is toggled, its label first; a row of tabs, one per label. Drawn by the theme.

**UI.FullScreen, UI.HeaderBar** - a view that covers the screen on the theme's background (the app's root, and the chat through `FullScreenDialog`, whose window covers the whole screen, hides the navigation bar and paints under the status bar the activity's band, its colour and the tone of its icons copied); the band at the top of such a view, its title and its buttons in a row.

**UI.StatusIndicator** - a status pill: the screen names the status (`StatusColor`: success, warning, error, info, quiet), the theme gives its colour (`UI.statusColor` for an icon's tint).

**UI.SliderField** - a scale; without an answer, no handle and "—". Its track bears marks, answered or not, which say it is a scale: one per stop, evenly spaced and fewer past 20 intervals (`SliderSteps.marks`), drawn by each theme under its handle (`scaleMarks`; the default theme's are Compose's, one per stop). `showValue` false leaves its number out, for a caller that shows it in a field beside it (the « Background » page).

**HueSlider** (the theme's) - the hue shift slider: its track is the colour each shift gives the theme, bordered, the thumb laid on it; a touch or a drag goes through `horizontalPick` and `RangePick`.

**UI.Divider** - a horizontal line that separates two parts of a screen or a card, drawn by the theme.

**UI.MarkedIcon** - the icon of a tile (a zone's, a tool's, a routine's) and its two pills, each in its corner: at the top `UI.WaitingMark`, when one of its entries waits for the user (`ToolTypeContract.getWaiting`, counted by `tools.waiting`, read in `LocalWaiting`, which also counts the unread routine runs for a zone's tile and a routine's); at the bottom `UI.RunningMark`, when a stopwatch runs on one of its entries, for any tool type (`tools.running`), or when the AI's session now is a run of the routine (`AIOrchestrator.currentState`), both read in `LocalRunning`, a zone marked for either. Every tile is drawn by `UI.LookCard` from its look, in the theme's zone frame on the home screen (`ZoneCardContainer`) or its section frame (`ToolCardContainer`). Their shape is the theme's (`ThemeContract.WaitingMark`, `RunningMark`).

**UI.Drawing** - a drawing made of shapes placed in pixels (`core/drawing`: rectangle, path, symbol, arc, segment, text, tip, icon), laid out by whoever makes it — a chart (`tools/chart`), later a preview on a tile — and drawn by the theme (`ThemeContract.Drawing`). The colours there are meanings, never values: a name of the palette (`TagColor`), the mix of two for a quantity, or one of the theme's inks (strong, medium, light); a "missing" rectangle marks what could not be read. An icon is a name of the vocabulary, which each theme draws with its own icons (`DrawingIcons`), the retro at a whole number of screen pixels per pixel of its icon. The texts are measured in the style the theme gives drawings (`drawingTextStyle`) before being placed. The theme also gives the size of a pixel of its drawings (`drawingUnit`: a screen pixel for the default theme, the whole factor for the retro), on which whoever lays out sets a bar's width. No primitive knows what it represents: what a touch finds is the business of whoever made the drawing.

**Diagrams** - boxes, frames and arrows laid top to bottom (`core/drawing/diagram`: `DiagramSpec`, `DiagramScene`, `DiagramParts`, `DiagramView`), placed by `core/drawing/layout/GraphLayout` (Kotlin without Android): the Schema is its canonical tool, the Path another user, its colours coming from states (docs/TOOLS.md « Schema », « Path »). The app measures the boxes and their texts, the layout gives positions and right-angled lines, the theme draws. Layered, group by group: a group is an opaque box for its parent, an arrow entering it cut at its edge. An arrow ending on a group stops on its border: at the middle of the side, or at a place of its own among the arrows going through that side to a box inside, those arriving at it and those leaving from it each at theirs. In front of what an arrow ends on, a straight length is kept for its head (`headRoom`). A box is measured on its text, cut with « more »; its icon above its text at its size (`icon_size`: small, before the text a line high; medium, the default, and large, above, two and three lines high), kept at every level and direction; painted `outline` (its colour pale under its border), `full` (a fill at 60 %, the text in the theme's ink) or `faded` (all at 40 %), a frame one step paler, and at the shape and dot levels full as the full shape, outline as a pale fill in a thick border. Childless children a box reaches by identical arrows make a block in rows of the screen's width, reached by one arrow; a group whose boxes have no arrow between them nor outside is laid likewise. **In parts**, a holding box's content reads as stacked parts in an order its arrows allow: an arrow to the next part is a short straight line across the gap (1.5 times two rows', so that a part does not read as one more row); any other (skipping parts, from inside a part) becomes a pair of lettered references, small circles laid as boxes in the group of each end, a touch scrolling from one to its twin, as a flowchart's off-page connectors; in a stack each part takes the widest one's width, only rectangles, rounded ones and pills stretching. Left out: a degree of linearising and its slider, a plan followed by a section per group, an automatic cut. Too wide, the drawing tightens its texts and gaps, shrinks to 75 % (not in a theme of whole pixels), then scrolls sideways; never folded to fit, a box folding only as its owner says. On a tile, which does not scroll, levels of detail from the richest: text, compact (the icon and a cut short line, no arrow labels), icon alone, shape, dots; a level holds while the drawing reduced to the tile keeps a share of its size (0.6 for text and compact, 0.5 below), starting from the level the boxes' area predicts (`DiagramDetail`, a factor 8: with 3, each tile placed twice), each level placing the drawing again at its boxes' sizes, the richer ones tried in turn where the one predicted holds at full size (a chain, which its area judges badly), the log saying each try (« Schema tile laid out »). A tile whose body has more columns than rows (4×2, 4×3, 4×4, 2×3) draws left to right, laid as top to bottom turned (`LayoutOptions.across`), a group's title then in a band at its frame's left; the direction is read on the cells, never by laying both ways to keep the best, which would double the time. Measured: 135 to 343 ms per state on the phone in debug for 12 boxes, off the screen's thread; deduced, not measured: the cost follows the arrows more than the boxes (crossing arrows make the order search, a long one adds a waypoint per layer), the levers known (keep the drawing while nothing changed, recompute only the group touched).

**UI.ReorderableColumn** - a list reordered by dragging each element's handle (`DragHandle()`, last on its line, at the right, only the cross that removes the element after it). The gesture, the place of arrival and the scrolling near an edge are the core's; the handle and the lifted element are the theme's (`ThemeContract.DragHandle`, `ReorderItem`). Each list keeps its order, nested or not: an element never leaves its list. The new order goes out once, on release (`onMove(from, to)`); "move up" and "move down" stay accessibility actions of the handle.

**RemoveMark**, **Removable** (`core/ui/components/Removable.kt`) - the red cross without a frame that takes a line out of what is being edited (a list of a config, filters, times, files) or empties a field, without asking. `Removable` lays it outside the element's card, on its right, at the height of its first line where it is unfolded (`top`). A deletion that asks first is a framed button, `ActionButton(DELETE)` with `requireConfirmation` or its own dialog.

**`required`** - each input receives it, without a default value: true for a field that can be empty and blocks validation while it is; a field that always has a value (filter, selector) is not. The theme marks it its own way (`FieldLabel`, an asterisk in the default theme); an input in several parts (range, duration, multiple choice) marks its common label.

**UI.FormActions** - a standard container for form buttons with ActionButton (SAVE, CANCEL, conditional DELETE).

**ButtonRow** - every row of buttons: side by side if they all fit at their width, otherwise each on its line at full width, in the order given (the primary first) — never only some sent to the next line. `UI.FormActions` is its centred version. A button stretches by reading `LocalButtonFill`, which each theme honours. A text does not share its buttons' line: it goes above.

**SideBySide** - two fields or two facts on a line (a unit and its decimals, a sort's field and its direction, a run's tokens and cost), one under the other by themselves where one would not hold what it says in its share of the width: a narrow screen, a large text. Each (`Beside`) gives the texts it must show on one line, its label and all its options, so that a choice moves nothing; they are measured in the theme's text. No setting asks for it. Two fields in a `Row` with weights are to go through it; a text with its button or its handle is not.

**IconBrowser** - the vocabulary of icons browsed, by the picker (`IconSelector`) and by Settings › Icons alike: a search on top over every pack, the packs, a pack's categories, its icons. A touch chooses in the picker; in the settings it opens the icon (its name, what employs it, its deletion when its pack is imported), and a pack opened has its management at its head.

**ChoiceGrid** - choices of a same size (colours, icons): as many columns as the width holds at the size of a sample cell, each line shared in equal parts; never a number per line written in a screen. Elements of different sizes (pills, values) wrap through `FlowRow`.

### Help
**What it is** - what a setting's name does not say, for the user, written after `docs/WRITING.md`: what they do, then what the app does in return. A better name is looked for first; a setting whose name is enough has none. It is declared on the setting (`SettingNode.Help`: a field, a list, the values of a shortcut's fields), apart from its `description`, which the AI alone reads in the schema
**Shown** - by the form, behind a « ? » right after its title (`WithHelp`, `HelpBeside`), an icon alone, muted, which takes nothing of the input's width, whose touch unfolds the text under the title, never in a window, so that the setting stays in sight. What has a consequence to know beforehand (entries sent to the AI, a choice that cannot be taken back) is `shown`: always there, without a button. An option of a choice explains itself once chosen (`SettingNode.Variant.caseHelps`)
**A tool type's words** - what its tile shows bears its own names in its config (`ToolTypeContract.getTileWords`): a Tracking's body is its « Shortcuts », not « Content »

### State/Controller pattern
**RecordingController** - the business logic exposes an observable `StateFlow<RecordingState>`. Actions through methods (start, pause, resume, validate).

**RecordingDialog** - pure UI observes the state and delegates the actions. Cleanup through DisposableEffect.

## Cards and containers

### Full-width cards
UI.Card with type CardType.DEFAULT, content in a Column with internal padding `UI.Space.L`. A section header (`CardType.SECTION_HEADER`) is not a card, in any theme: its title on the screen's background above a line, the tiles below staying the only cards.

### Titles and sections
- **Main title**: UI.Text with TextType.TITLE, fillMaxWidth and textAlign Center
- **Section title**: UI.Text with TextType.HEADING in a Box with horizontal padding
- **In a config**, three levels: a section is a frame, its title in TextType.SUBTITLE, never a LABEL above a group of settings; a setting bears its name in a field name's style, one that opens a page included; a help is the small text under its setting

## Recreation of the activity

The app is portrait, but for what is open over the whole screen (a video, an image, a Session's video, a chart, a Schema), which a button turns on its side (`Turned`, `Turnable`, `core/ui/components/FullScreenDialog.kt`), never the way the phone is held: the activity is kept through that turn (`configChanges`). It is still recreated (dark theme toggled, language changed, activity not kept by the system): every `remember` starts from zero and every `LaunchedEffect` runs again. Three rules, each with the tool that applies it.

### 1. rememberSaveable for what the user produced

**rememberSaveable**: form inputs, selections, filters, current page, tab, open window and what it edits.

**remember**: reloaded data (`entries`, `toolInstance`), loading indicators, temporary messages (`errorMessage`), drop-down menus.

A type the Bundle cannot carry goes through a saver of `core/ui/StateSavers.kt` (`JsonObjectSaver`, `FieldDefinitionsSaver`, `FieldValuesSaver`, `NullablePeriodSaver`, `MessageSegmentsSaver`, `serializableSaver(serializer)` for any `@Serializable` type…): `rememberSaveable(stateSaver = JsonObjectSaver) { mutableStateOf(...) }`. A loaded object being edited (entity, occurrence) is kept by its id and found again in the loaded list. It is this id that is passed to the child screen and decides update or creation, never the object found: the list reloads after the recreation, and the object is `null` meanwhile. A type not covered → add a saver in that file, not at the call site.

### 2. Load the stored content once per screen: rememberLoadOnce

A `LaunchedEffect` that fills the form runs again after the recreation and overwrites the restored input. `rememberLoadOnce(keys) { ...; true }` (`core/ui/LoadState.kt`) loads only once per screen — again if the keys change — and returns a `LoadState`:

```kotlin
val configLoad = rememberLoadOnce(existingToolId) {
    if (existingToolId == null) return@rememberLoadOnce true  // creation: nothing to load
    val result = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to existingToolId))
    if (!result.isSuccess) return@rememberLoadOnce false
    name = ...                                                  // fills the saveable states
    true
}

if (configLoad == LoadState.LOADING) return UI.LoadingIndicator()
UI.ToolConfigActions(..., saveEnabled = configLoad == LoadState.LOADED)
```

### 3. An action works only on loaded data

Before a load or after its failure, the screen shows default values: saved, they would overwrite the stored content, without an error. Save (and any action that reads the loaded data) is therefore disabled outside `LoadState.LOADED`, or hidden while the screen loads.

To go back to the first page when a filter changes, `OnChangedEffect("$filter|$period") { currentPage = 1 }`: a `LaunchedEffect` on the filters would also fire at the recreation and lose the restored page.

## Tables and lists

### Weight pattern for tables
A Row with fillMaxWidth, columns in a Box with weight to share (e.g. 1f for actions, 4f for content), contentAlignment Center for buttons.

### Specialised business components

**UI.ZoneCard** - a zone's tile on the home screen (`UI.LookCard`, in the theme's zone frame): its blocks on the cells of its frame (`tile_parts`, docs/TOOLS.md « Tiles »), its title — its icon and its name, as its layout says: side by side, laid as a tool's header, the icon at the start so that the icons of zones one under the other line up; one over the other, or one alone, centred — and its pieces, one per thing it shows (`thing`), each drawn by that thing's own tile with the parts its choices (`show`) lay in the piece's block (`LocalInnerParts`, `PieceContent`): its icon smaller than the zone's (`LocalZonePiece`, two thirds), a touch doing what its tile does in its zone, a long touch the zone's, its config (`LocalPieceLongClick`). A piece whose thing is no longer in the zone is not drawn, and stays in the list. Each piece is boxed, its title standing free (`TileBands.rules`): a rule across the columns of the boxes above and under it, to the side or to the column it ends on (`UI.TileRule`, `TileRuleEnd`), one between columns after each box short of the side (`UI.TileColumnRule`), what no block takes left open; the rows and the columns are bands of equal size between the tile's seen edges (`TileBands.bands`, `zoneTileInsets` of the theme), a fixed tile's height cut into as many, a tile that follows its content as tall as its rows. Its config edits its blocks (`ZoneTileEditor`): a frame « Ce que montre la tuile », one line per block, its title then its pieces, each its letter, its name, a piece's thing's kind under it, unfolded by a touch to set it (the title's layout, its cells, a piece's choices), « Ajouter une pièce » laying a thing's icon at once (`PieceChoice`); then the grid of four columns at the theme's cells and gaps, the zone's tile drawn behind its frame, each block in a page tile's frame (`ToolCardContainer`) showing its letter and its title; a touched block brings its remote control up right under the grid (`MoveRemote`: its name, then its arrows and « Terminer »), at the bottom of the screen while that place is below it and the grid shows, its arrows moving it (`TileLayouts.moved`: over the other blocks, into empty rows, rows opened going up, an empty row never closed); a block grown pushes down those it covers (`TileLayouts.resized`); what does not hold said under it, as saving refuses it (a block astride the frame's edge, two overlapping, no title in the frame, or two).

**UI.ToolCard** - a tool instance's tile (`UI.LookCard`): its parts, laid from its choices (`tile_show`), drawn from what its tool type gives (`ToolTile`: summary, glance, body, gestures, short value), onClick and onLongClick.

**SectionTiles** - the tools, the variables and the routines of a section on their grid of four columns (`SectionTile`, each drawn by `UI.LookCard`: a tool's by `UI.ToolCard`, a variable's by `VariableCard`, its value as the preview, a routine's by `RoutineTile`). In edit mode (`GridEditor`, the whole page at once, opened by the `ARRANGE` button of its header, beside its + and before its gear (`GridHeaderButtons` in `PageHeader`'s `beforeRight`, once for the page: adding chooses a group in what it creates), the theme draws the cells (`ThemeContract.GridCell`), and `GridEditBar` stays under the screen for as long as the mode lasts: it names the mode, says to touch a tile, and closes it with « Done », as the phone's back key does, the move in progress written. A touch selects a tile, which the bar's arrows move (`Grid.move`) within its section; past its section's top or bottom, an arrow takes it into the section above or below, in the page's order (its groups, then « Ungrouped », always shown in edit mode, last), entering by the side it crossed (`Grid.enter`: at the bottom of the section above, on a new row, in its column; at the top of the one below, the others moving down), its group becoming that section's. Validating writes the move at once, every section it touched in one write and one step of the history (`zones.place_section` and `zones.place` with `sections`, `SectionGrid.placeSections`), "Cancel" puts them back as they were. The theme draws each tile according to its state (`ThemeContract.GridTile`: none chosen, chosen, set aside, the others of its section while one is moved): the default theme pales, the retro dithers in a checkerboard, its open pixels falling on the cells' dotted lines (`RetroChecker`), which thus show through. The home screen lays out its zones the same way (`GridLayout`, `ZonePositions`, `zones.place`), a zone at any tile size (`UI.ZoneCard`), set with it (`tile_size`).

**Hidden tiles** - any tile of a page (a tool, a variable, a routine, a Task, a readout, a zone on the home screen) may be hidden (`hidden`, a column beside its place): it stands in its group's hidden part, a section of its own just after the group (`Section`, its key `Section.key` in the grid editor), with its own grid, its place counted there. A button of the header (`HiddenTiles` in `GridHeaderButtons`, there when the page has hidden tiles) shows them, never remembered from a visit to the next, and bears the waiting mark when a hidden tile waits or runs. A group whose tiles are all hidden goes, title included, while they are. In edit mode every hidden part is there, empty ones included: an arrow takes a tile down into it, which hides it, « Hide » in the bar sends it there at once, at the first place free that holds it, a row opened at the bottom only when none does (`Grid.settle`), « Show » back to the end of its group. Hiding touches the page alone: a readout keeps its place at the head of its page or group, a piece of a zone's tile stays on it, and the AI sees hidden tiles marked (`ZONE_CONTENTS`, `PAGE_PLAN`, `"hidden"` in `ARRANGE_PAGE`).

## Widgets

A widget of the phone's home screen is a tile of pieces (`core/widgets`): a row, a column or a grid of pieces, each in its form and with its gesture as on a zone's tile (`TilePieces`, docs/BRICKS.md, « Gesture »), one launcher cell per icon. No widget shows a tool's summary or body: the launcher draws a widget from a limited description (`RemoteViews`), outside the themes.

- Its pieces are its own, chosen anywhere in the app by the zone's editor (`PiecesEditor`, `PieceChoice` without a zone), with « Names under the icons », on its settings screen (`WidgetConfigActivity`), which Android opens when the widget is placed, and on Android 12 and later from the widget's « Settings ». It is the only activity besides `MainActivity`, drawing no place. Its row in the table `widgets` (`WidgetEntity`) is kept under the number Android gives it, written by `widgets.set` after the one check of a tile's pieces (`PieceCheck`, against every piece of the app), deleted when the launcher removes it. Neither the AI nor the connector reach it, nor a backup or a part; a restoration leaves the table as it was (`BackupService.wipeAllTables`).
- Its layout follows the shape the user gives it (`WidgetLayout`): wider than tall a row, taller than wide a column, a square of more than one cell a grid row by row; a pair takes two cells in that direction; what does not fit is left out, from the first piece that does not.
- One drawing whatever the app's theme (`WidgetDrawing`): the default theme's badge in the tool's colour, its mark and its gesture in the badge's tones reversed; each cell an image drawn in the light palette and in the dark one, the launcher showing the one the phone is in (`values-night`). A readout and a variable as a pair show their value under the icon, in the readout's state colour, without a name.
- A touch on an icon opens the app on its thing (`WidgetPieces.placeOf`). A gesture that opens nothing (`Gesture.opens` false: a Tracking's « + » that notes at once, a Task, a routine run) plays without opening the app (`WidgetGestureReceiver`, `ToolTypeContract.playAtOnce`), what it did or why it failed said in a toast. A gesture that opens something opens the app on the tool's page, where `WidgetGestureHost` plays it as the tool's tile does, or a routine's conversation. Back on a place a widget opened returns to the phone's screen (`Navigator.openFromOutside`).
- It is drawn again at each write (`DataChangeNotifier`, every widget, half a second after a burst), at the start of the app's day by an alarm, and when the launcher gives it a new size; never on a period.

## Navigation and states

### The stack of places
A screen one may want to reach or find again is a **place** (`core/navigation/Place.kt`): the home screen, a zone, a tool, a config, a page of the Settings, an identity, an AI provider and the choice of its kind, a routine, the conversation… It has an address (`zone/<id>`, `tool/<id>/<zone>`) and knows its parent. A page inside a tool is one too (`Place.ToolPart`, `tool_part/<id>/<zone>/<part>`, its parent the tool): the tool type names it and draws it (`ToolTypeContract.PartScreen`), its screens opening it through `LocalToolParts` — the edit of a Path's stage. `Navigator` holds the stack, the home screen at the bottom: a screen opens a place through `Navigator.push`, leaves it through `Navigator.pop`, gives its place to the next step through `Navigator.replace` (a provider's kind chosen, its config opened: going back skips the choice), and `MainScreen` draws the top one (the conversation lays itself over the one below). Opened from outside (`Navigator.open`: a notification, a tool asked for elsewhere), a place rebuilds its parents if nothing is open, otherwise stacks alone. What a Reference designates opens over the place on display through one door, `openThing` (`core/navigation/OpenThing.kt`: a schema's box, a brick's reference), an event or a readout, without a page, on its zone. The stack is saved as addresses with the activity's state; each place keeps its `rememberSaveable` as long as it stays. Passing windows (confirmation, input, picker) are not places: an `if` on a state of the screen that opens them. A full screen one opens and leaves is one: only going from one place to another plays the theme's enter and back sounds. The stack's rules, without a phone: `PlaceStackTest`.

### What a place shows, coming back
A long text on a page one reads is cut at a few lines (`Clipped`) and read whole on a place of its own (an identity's texts, `Place.IdentityText`), never unfolded in place: the page keeps its length.

A place left in the stack keeps only its `rememberSaveable`, the scroll position among it: what its screen read into a plain `remember` is gone. Coming back, it would start empty or « loading », a chart computing for a second, the page shorter meanwhile: the scroll position is cut to what fits and lost, and the page jumps when the content arrives. What a screen or a tile reads to show (a zone's tiles, a tool's page, a tile's reading, a chart, a readout, a variable's value) is therefore held in `rememberShown(key)` (`core/ui/Shown.kt`): it starts from what that key last showed while the app runs, reads again behind it, and the new reading replaces the old one in place. A screen shows « loading » only while it has shown nothing yet. What takes time to compute (a readout, a variable, a chart, a schema, a Path) goes through `rememberReading(key)` (`core/ui/Readings.kt`) rather than a `LaunchedEffect` of its own, which its screen left would cancel, its work lost: it computes off the screen's thread, finishes and is kept though its screen was left, and is taken up by the place come back to, unless something was written since it began (`DataChangeNotifier.written`), which starts it again. Moving fast piles nothing up: one per key, four at once for what is on screen, the last two left going on beside them and the ones before given up (chosen, not measured), and what waits its turn never begins once no screen awaits it. Readouts and variables read together (`ReadTogether`): one after another, at one instant, in one `ReadingScope`, what several read being read once. Memory only, never stored nor a source of truth: the oldest values leave past 512, a key names the thing shown (`tile:<id>:<state>`, `page:<id>:<state>`, `zone:<id>:<list>`).

A tool, a routine and a Task have the same two places: a page one looks at, opened by a touch on the tile (a tool's entries, a routine's or a Task's state and runs), and a config, opened by a long touch, by the page's gear, and by its zone's + for a new one, which nothing makes before Save (`ToolConfig`, `RoutineConfig`, `TaskConfig`). A config shows its look and its group, then what the thing does (a routine's message, a Task's steps), then its settings by section; a copy comes from « Copy » in the zone's add menu, without a group, and is born off. The same menu makes a variable, its group chosen on its screen, and an event of the zone (`EventForm`).

A place's header (`UI.PageHeader`) lays a bar above the title: the left button (back, settings) and those that follow it (`afterLeft`: the Guide's book on the home screen), the right button (the gear) at the end and those before it; under the bar, on a line of its own across the whole width, the breadcrumb (`BreadcrumbLine`, read in `LocalBreadcrumb`) — the places before, each touchable. The theme draws only the title, across the whole width (`ThemeContract.PageHeader`). A place names its breadcrumb entry (`Navigator.name`).

The conversation button floats at the bottom right of the places one consults (`Place.chatButton`: home screen, zone, tool, Guide, routine), never on a form. A screen of these places scrolls by `Modifier.pageScroll()`, which leaves it room at the end of what scrolls and hands the scroll to « back to top », or is a lazy list holding `rememberPageListState()` with `chatButtonEnd()` as end padding, which `scripts/check_chat_space.py` checks; what holds fixed controls at the bottom while it shows hides it (`HideChatButton()`: a tile's move bar, a running Session). « Back to top » faces it at the bottom left, on the same places and on a long page without it, an identity and its texts (`Place.toTopButton`; `pageScroll(chatSpace = false)`) (`ScrollTop`, `ButtonAction.TO_TOP`, drawn by the theme's `FloatingButton`): shown once the top of the page shown is more than a screen away, gone with it, and taking the page back up by scrolling; it costs the content no room. The sounds of going and coming back are played by the stack, never by the gesture: a button that changes place (`BACK`, `CONFIGURE`, `VIEW`, `AI_CHAT`) plays nothing.

### What a touch sets going
Four things a touch shows, each at its time (`core/ui/Pressable.kt`, `core/ui/Work.kt`, `core/ui/Readings.kt`). The times are chosen, not measured.

- **The press**, at once and 120 ms at least: in a page that scrolls, Compose says a short tap pressed and released in the same instant, which no frame draws. `Pressable` holds it, for every theme without a ripple; a press that turns into a scroll goes at once.
- **The work**, past 200 ms: the theme's waiting mark (`LoadingIndicator`) takes the place of the button's word or icon, in its ink, the button neither greyed nor resized, 300 ms at least so as not to flicker. A screen launches its work on `rememberWorkScope()`, never on a coroutine scope (`scripts/check_touch_work.py`): what is launched while a button of `UI` answers its touch is that button's (`ButtonWork`), which ignores another touch until it ends. No screen keeps a flag of its own (`isSaving`) nor disables a button at work: disabled, it would play the refusal. Gestures of a form that exclude one another (save, delete) go through `launchAlone`, one at a time in the scope. In a theme, the word and the icon of a button are laid in `Waitable`.
- **Its end.** A form with a place or a window of its own closes, without a message: what it changed shows behind it. A message says « saved » only where one stays, or where nothing on the screen shows the result (an entry added from a tile). A window closes once the work has succeeded, never before: refused, it stays with what was entered, and the reason is said; a confirmation closes once answered.
- **A value being read again**, past 200 ms: what was shown stays as it is, the small waiting mark in the corner of its tile, or between the two buttons of its page's header (`Rereading`, around each tile and each tool's page; `rememberReading` tells it). After a write, a Path or a chart may take seconds to follow.

### User feedback
UI.Toast with a message and a Duration (SHORT/LONG) for what the app says after a gesture: one message at a time (`Toasts`), a new one taking the place of the one shown — ten gestures in a row say the last, not ten times the time of one —, the message whole in the theme's band (`ThemeContract.Snackbar`) at the bottom of the screen, its time growing with its length, gone at a touch. It can bear one action, a button in the band that runs it and takes the message away (« Undo » after marking a message read). Android's toast is not used, which cuts a message at two lines. The page and every window above it hold a `ToastLayer()` (`FloatingDialog`, `FullScreenDialog`, the dialogs built otherwise), and only the one on top shows it, so that a dialog never hides it. A gesture that restarts the app says its message at the next start (`Toasts.showAfterRestart`).

## Themes and customisation

### Themes
What a theme is, its settings, and the recipe to code one: `docs/THEMES.md`.

### Standard spacing
- **Between sections**: spacedBy(UI.Space.L)
- **Vertical screens**: padding(vertical = UI.Space.L)
- **Inside cards**: padding(UI.Space.L)

## Standard loading/error pattern

### While a content is read
- `UI.LoadingIndicator()` where the content will stand, never a text « loading »: it keeps its place from the start and is seen past 200 ms only, a short reading showing its content at once.
- The header first, so that one can already go back: a tool's page not read yet is `ToolPageLoading()`, its name, icon and buttons known from its place (`LocalToolPage`); any other page that knows nothing yet is `LoadingPage(onBack)`.
- An error is a toast, by a LaunchedEffect and a reset, or stands in the content's place when there is nothing else to show.

### FORBIDDEN: silent default values
Always check config != null before use, no default values that hide errors.

## Time selection

### Period types

```kotlin
data class Period(val timestamp: Long, val type: PeriodType) // Absolute period
data class RelativePeriod(val offset: Int, val type: PeriodType) // Relative period (offset from now)
```

### Period components

**SinglePeriodSelector** - navigation with arrows, period, onPeriodChange, showDatePicker, useOnlyRelativeLabels.

**InstantPicker** - the only input of a date or an instant (an entry's DATE or DATETIME field, a period's bound): a custom date, a relative date (unit, offset, start or end), now, without limit for a bound. It edits a `TimePoint`. With a reference (`hasReference`), a relative date and now are stored as they are, resolved each time; without a reference, the clock resolves the choice on the spot and the date obtained is what is stored.

**PeriodPicker** - two `InstantPicker` (from, until) that edit an `EntryPeriod`; it names the context's reference once ("Relative to: the instant read").

### Labels logic
**useOnlyRelativeLabels**:
- `false`: "Week of 15 March"
- `true`: "125 weeks ago"

### The period computations
They live in the core, `core/selection/Periods.kt`, beside `TimeResolver`; the selector reads them, never redoes them:
- `normalizeTimestampWithConfig()`: the start of an instant's period, from the day of the app that holds it
- `getPeriodEndTimestamp()`: the end of a period
- `getNextPeriod()` / `getPreviousPeriod()`: the neighbouring periods
- `resolveRelativePeriod()`: a `RelativePeriod` as a `Period`
- `periodOfDay()`: the period of a day chosen in the date picker

## Usage rules

### Do
- **ActionButton** for standard actions (SAVE, DELETE, BACK)
- **UI.Button** for dynamic texts and complex content
- **FormActions** for all form buttons
- **Box wrappers** for UI.Text's layout and interactions
- **Centralised validation** through SchemaValidator
- **`rememberWorkScope()`** for what a touch sets going
- **rememberSaveable** for business and navigation states (survives the recreation)
- **remember** for reloaded temporary states (data, messages)

### Avoid
- Mixing ActionButton and UI.Button in the same screen
- Manual Row/Column buttons instead of FormActions
- Layout modifiers directly on UI.Text
- Default values that hide config errors
- Hardcoded strings (always s.shared/s.tool)

---

*The UI favours consistency and simplicity without sacrificing flexibility.*
