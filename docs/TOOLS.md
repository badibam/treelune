# Tools and extensibility

A guide to understanding and creating tools in the modular architecture.

## Fundamental concepts

### Tool type vs tool instance
- **Tool type**: static metadata and behaviours (e.g. TrackingToolType)
- **Tool instance**: a specific configuration in a zone (e.g. "Daily weight")

### One instance = one concept
- **Tracking**: 1 specific metric (weight, mood, etc.)
- **Path**: 1 plan of bricks, each placed in a state by rules, lived run after run
- **Chart**: 1 chart, which can layer several layers or repeat by category
- **List**: 1 themed list (shopping, tasks)
- **Records**: 1 table of records (foods, books, contacts)
- **Journal**: 1 kind of journal (reflections, dreams)
- **Note**: 1 individual note
- **Message**: 1 scheduled message/reminder
- **Agenda**: 1 themed calendar (medical, personal)
- **Study**: 1 set of questions to review, written in it or drawn from the rows of another tool

### Custom fields

All tooltypes support **extra fields** defined by the user to extend the data.

**Structure**:
- **Definitions**: in the config's `custom_fields` array (name, display_name, type, always_visible)
- **Values**: in the data's `custom_fields` object (key = the field's name)
- **Types**: single source `FieldType` — TEXT, NUMERIC, SCALE, CHOICE, BOOLEAN, RANGE, DATE, TIME, DATETIME, DURATION, REFERENCE, FILE, IMAGE_ZONE
- **Validation**: built automatically into the enriched data schemas

**Pattern**: the data schemas need `toolInstanceId` to be enriched with the custom fields.

#### `name` is given, never chosen

`name` is the technical identifier: the key the values are stored under. It is given by `ToolInstanceService.processCustomFields` from `display_name`, and by it alone — neither the configuration screen nor the AI supplies one. A new field therefore arrives **without** `name`; `display_name` stays freely changeable.

Consequence: a `name` sent in a config update must name an existing field, otherwise the update is refused. This is what makes a renaming impossible to express rather than detected afterwards — the fields are compared by their `name`, so a renaming would come out as a removal followed by an addition, and the removal erases the field from all the entries.

Removing a field from the list stays an ordinary removal: its values are erased, that is what it means.

## Tool architecture

### Physical structure
The folder tools/[type]/ holds:
- ToolType.kt (contract and metadata)
- Service.kt (business logic)
- Dao.kt (data access)
- Data.kt (database entity)
- ui/ (usage screen and display; the config screen is the core's)

### ToolTypeContract interface
The main interface, with methods for:
- **Metadata**: getDisplayName(), getUsage() (the `usage` text: what the type is for, what it already does by itself, what it is not for; read by the AI always in English, shown by the Guide), getAIDetail() (what only the AI reads besides, none by default: its rules of use and its ergonomic tips, what the descriptions cannot imply), getSuggestedIcons(), getDefaultIconName(), getFamily() (`ToolFamily`: note, plan, practise or visualize, the family its tile stands in, in the add menu of a zone's section), getDefaultTileSize(), getDefaultShowFieldLabels()
- **Declarations**: getEntryFields() (the entries' fields), getEntryMeanings() (what each part every entry has means in the type, whatever the config: the name a tracking's thing noted, a record's key; the extra fields a questionnaire's questions, a table's columns; null keeps the core's text, and `data` is left null when its fields say it; read by the AI as the first level of the entry, `EntryDescription`), getConfigSettings() (its own settings, beside the common part `ToolConfigSettings`; those the type puts in no section, the core puts in a section named after the type, so that on screen everything is in a frame); schemas, default config and reading are generated from them; configWithOptionsAdded() for a type that declares an open choice in `data`; getOperations() (default: none), the operations its service runs on its entries beside the generic writes, each a name, a sentence and its parameters declared as fields (`ToolOperation`)
- **User interface**: getUsageScreen() @Composable; PartScreen() @Composable, a page inside the tool (`Place.ToolPart`, the edit of a Path's stage), which its screens open by `LocalToolParts` with a name of the tool type's making, none by default; rememberTile() @Composable, the tool's tile on a zone (`ToolTile`): its 2×1 summary, its body on the rows its size leaves it, and its preview in place of the summary in the sizes without a body (4×1, 2×2; the summary by default, the Chart's band), placed by `UI.ToolCard` beside the header; the body lays out its elements through `TileGrid`, by the width and the lines of text its config chooses (`item_width`, `item_lines`, what its type accepts and its defaults declared by `getItemSpec()`, null for a body that is one drawing): two columns of halves in a body 4 wide, one in a body 2 wide, each element as tall as its lines measured in the theme's text; a fixed body holds as many as fit, on places that never move with their number, its last place saying how many are left (« +12 »); each written by `TileLine`: on the left a checkbox or an icon, on the right a value or buttons that keep their size, in the middle the text on its lines, or a line and a second, quieter one below on the lines left; each type fills every size, with no default tile, and a tile opens the tool on an entry or a new entry, and any screen on a row of one of its views (`OpenAt`: `Entry`, `New`, `Row`, each tool type deciding what opening there means, its screen as usual where it has none); the config screen is generated from the declaration (`ToolConfigScreen`, `SettingsForm`), a schedule (`ScheduleSettings.group`) included
- **Discovery pattern**: getService(), getDatabaseEntities(), getDatabaseMigrations(), getScheduler()
- **Enrichment**: enrichData() (identity by default, automatic enrichment before persistence)
- **Rule between entries**: settleEntries() (default: nothing to change), see below
- **Without entries**: keepsEntries() (default: yes); a tool that shows the entries of others (the Chart) keeps none: no user fields in its config, and every write of an entry is refused; takesUserFields() (default: keepsEntries()), false for a tool whose entries the app alone writes from what the user does elsewhere (a Path's stages): no user fields in its config; userFieldsShownWith() (default: none), the option of a setting the user's fields serve, where the config decides whether the entries take any (a Study tool writing its questions, not one reading another's rows)
- **Config check**: refuseConfig() (default: nothing), what only the app's reading says beyond the schema (a column no source gives), asked at each creation and update; getRowFields() (default: none), the fields of the rows the config describes where a setting names them (`RowFields`)
- **Completion**: completeEntry() (default: the entry as it is), what only the tool type writes in an entry before it is checked, whoever writes it, with the entry as stored before: the ids of a new question, the answers a question removed takes along
- **Entry**: refuseEntry() (default: nothing), what an entry cannot hold beyond each field (a whole day with a duration), asked at each creation and update
- **Deletion**: refuseDelete() (default: nothing), what is not deleted by the ordinary write but changed (an occurrence of an Agenda series, which is withdrawn), with the means to read the tool's other entries, read only if it asks for them
- **Waiting**: getWaiting() (default: none), the conditions of an entry that waits; countWaiting() (default: null), for a type that counts itself what waits, for lack of an entry that holds it (a Study tool's due cards, due by the day): the tile bears the dot, and opens on the tool alone
- **Validation**: validateData() (delegates to SchemaValidator)

## Implementation method

**Golden rule**: always copy-paste Tracking first, adapt afterwards.

### Order of implementation
1. **ToolType** with its declarations (getEntryFields, getConfigSettings, defaults included)
2. **Service** with strict validation
3. **UI screens** with robust parsing
4. **Registration** in ToolTypeScanner

### Critical checkpoints
- SchemaValidator API: schemaType = "config|data"
- Services: tools.* uses tool_instance_id, tool_data.* uses toolInstanceId
- LaunchedEffect: all variables checked in the scope = dependencies
- Validation: on save only, not preventive

## Creating a new tool

### Base structure
1. **Data entity**: @Entity with id, toolInstanceId, timestamp, value (JSON), metadata
2. **DAO**: an interface with queries to fetch/insert/change the data

### Business service
A class implementing ExecutableService with:
- execute(), which validates through the ToolType then routes by operation (create/update/delete)
- Private methods for each operation, handling the CancellationToken
- Automatic validation through SchemaValidator

### ToolType implementation
A class implementing ToolTypeContract with:
- getDisplayName(), getUsage(), getDefaultTileSize()
- getEntryFields(), getConfigSettings()
- getUsageScreen() @Composable
- getService(), getDatabaseEntities()

### enrichData pattern
**Principle**: automatic enrichment of the data before persistence (called by ToolDataService for all entries).

```kotlin
override fun enrichData(data: Map<String, Any>, context: Context): Map<String, Any> {
    // Automatic computations, validations, enrichments
    // Tracking example: raw value → formatted display field
    return enrichedData
}
```

**Use**: unified UI + AI, pre-persistence logic without manual interception.

### settleEntries pattern
**Principle**: a rule that bears on all the entries of an instance, not on a single one. `ToolDataService` calls it at each creation, update or deletion of an entry of the tooltype, with the means to read all the instance's entries as they will be after the write — read only if it asks for them, a tool type without a rule not paying for the reading —, and the id of the entry written (null after a deletion). It stores the entries returned in the same transaction as the write. Unified UI + AI, like enrichData.

**Manual order**: `ManualOrder` (core) keeps the positions 0, 1, 2… without gap or duplicate, under `state.position`, for a tool type whose entries the user orders by hand (Notes, List). Writing position p places the entry at p and shifts the following ones; an entry without a position goes last.

### Passive and active tooltypes

**Principle**: there are only two planes of data. The **config** is what the tool *is* (its definition: template, formula, schedule); **tool_data** is everything it *records or produces* (inputs, occurrences, results). No third plane — the technical audit of failures belongs to the logging system.

**Passive** (Tracking, Journal, Note): the user writes into tool_data.

**Active** (Messages, Questionnaires): the system writes into tool_data, driven by the config. An active tooltype exposes an `execute` operation (`{tooltype}.execute` with `tool_instance_id`), declared in getOperations(), and usually a `getScheduler()`. Its occurrences are ordinary tool_data entries: queryable, open to statistics, migratable, visible to the AI, like any other entry.

**Occurrences with a life cycle**: an occurrence is not necessarily instantaneous. It can live (created → active → closed), in which case its data schema holds a `status` field and its requirements depend on it. The `status` filter of `tool_data.get` exists for these tooltypes.

### Registration
Added in ToolTypeScanner.getAllToolTypes() for automatic discovery.

## Examples of complete flows

### Nutrition flow
1. Food TRACKING (manual) → meals entered
2. Nutrition RECORDS (AI) → reference table of foods + RDA
3. Nutrition TRACKING (AI + #1 + #2) → automatic computations
4. JOURNAL (AI, based on #3) → daily reports
5. VARIABLES (core, based on #3) → totals of the day, periodic averages
6. CHART (App, based on #5) → visualisations vs RDA
7. ALERTS (App, criteria on #3) → deficiencies/excesses detected

### Configuration by the AI
**Principle**: the AI configures and manages complex tools automatically through JSON commands.
- **User**: defines the goal ("track my nutrition")
- **AI**: creates the chain of tools, configures the computations, defines the alerts

## Tool types available

### Tracking
**Use**: time-based quantitative/qualitative data
**Configuration**: value type (numeric, text, scale, choice, timer…), units (numeric: the list each entry takes its own from, a new unit entered joins it), predefined items (in numeric, a shortcut that has a value enters it with one touch: "Glass" = 1, "Half glass" = 0.5, "− Glass" = −1 for a count that goes down); a shortcut can also hold values of the user's fields (`extra`, `SettingNode.FieldValues`: "Salmon" designating the salmon's card in a reference field), which its entries take and the input window it opens shows filled, a field it leaves out at its default value; a free entry kept as a shortcut keeps the fields filled otherwise than by default. A choice also shows each of its options, as the yes/no shows its answers: recorded with one touch (named by its label, the user's fields at their default value), or through the prefilled input window. Without shortcuts, a free entry is named after the tracking, changeable; with shortcuts, it notes another thing and its name starts empty
**Examples**: weight, mood on a 1-10 scale, free food log

### Chart
**Use**: show the entries of other tools and variables, computing nothing but a line fitted to points, which is drawing: a total per day is a grid column or a variable, never an aggregation
**Configuration**: a subset of Vega-Lite, declared setting by setting (the form and the AI's schema are generated from it), its keys Vega-Lite's (`strokeDash` and `strokeWidth` included). `period`, the period shown, relative to the moment of display; `composition`: `layer` (one view), `vconcat`, `hconcat`, `concat` (views `{"title", "layer"}`, `columns` per row), `facet` (`facet.field`), `repeat` (columns, which the channels whose `field` is `repeat` take). A layer: `source` — `entries` (`selection` of a tool without its period, one row per entry: `timestamp`, `name`, its fields by path; or of one of its views, `view`, one row per row of it) or `grid` (calendar `step`, `columns`: a name and a term, variable or reading, read at the end of each step; a reading without a period reads its step; the row also has `timestamp`, `weekday`, `week`); `transform` (`fold` with `as`, `flatten`, or a fitted line, below); `mark` (line, point, bar, area, text, arc, tick, rect, with its styles); `encoding` (x, y, x2, y2, color, size, shape, opacity, strokeDash, detail, order, text, theta, radius: `field` among the layer's columns, `type`, `scale` — `domain`, `zero`, `nice`, `reverse`, `range` in names of the palette —, `axis` — `grid`, `orient` left or right —, `stack` — `none`, `zero`, `normalize`, required on bars or areas split by a category —, `legend`, `condition` — the Condition brick on the row's columns — and `value`). `ChartCheck` refuses what the schema does not say: a column no source gives, a channel its mark lacks, two kinds of values on a shared axis, two units on the same side
**Data**: no entry of its own (`keepsEntries`). `ChartSources` reads one table per layer: the entries through `tool_data.get`, a grid step by step (`GridSteps`, the current step read at now) through `variables.evaluate` and `readings.read` with `at`, one column per call; a value in failure is a marked cell, drawn as a hole, except on a line or an area, which passes over a step without any entry and breaks on any other failure. The tool lays out the chart (`ChartSceneBuilder`: scales, ticks, stacking, legend) as a drawing of the core's shapes (`core/drawing`), which the theme draws. The screen: the chart, its legend, and what the finger touches (all the row's columns, or the cause of a hole and its entries, which open in their tool); read again when an entry or a tool changes. The tile (`rememberChartTile`): as summary the period and the last value of the first series; as body its marks as a band (EXTENDED), the chart reduced (SQUARE) or whole (FULL) (`ChartDetail`); a touch opens the tool

**A fitted line** (`Transform.Fit`, `ChartFits`): a layer of its own over the points, its mark `line`, its last transform Vega-Lite's `regression` (`method`: `linear`, `quad`, `poly` with `order`, `log`, `exp`, `pow`) or `loess` (`bandwidth`), with `on` and `groupby` (a line per category; a facet parts the lines by itself). Computed once, in the core (`core/fitting/Fit`), which the Statistics tool is to share. `extent` prolongs it to a number, `extent_date` to an instant, fixed or relative to the moment of display: a departure from Vega-Lite, in a key of its own because a number kept where an instant is expected would reach the AI as a date; a smooth curve has no formula past its points, and takes neither. A line waits for one point more than what determines it, and a method that does not read a value at zero or below draws nothing: the reason stands under the chart (`ChartTable.missing`), and no point is left out by the app. `log` and `pow` are refused along a date: their result would depend on the day counted from. A touch reads the line where it is touched, and a straight one's pace, by the day, the week, the month or the year as its points cover more time. On screen, « Add a line » on a layer of points writes the layer already filled in (`ChartLines.withLine`), not in a `repeat`, whose column changes from view to view; the line's layer warns when its rows are no longer those of the points. Not done, on purpose: a moving average (a variable read step by step gives it), a fit setting on the layer of points (a key outside Vega-Lite, styles said twice), R² on touch, a unit of pace to set

### Journal
**Use**: free text entries with dates
**Configuration**: entry template, suggested frequency

### List
**Use**: the present state of what remains to do (shopping, tasks, checklist), without history: what was done and when belongs to an "occurrence" tracking
**Configuration**: `name_length`, how long an item may be, as a Records tool's names (`NameLength`, short by default); `group_by`, a user's field of a single choice its items are grouped by (`EntryGrouping`, shared with Notes: a section per option, those without a value last, the manual order within each section, the checked items one section after every group; the field cannot be removed nor turned multiple while it groups; each « + » adds where the item lands, through a window, a section's on its header with its field filled); `remove_when_checked`, a checked item is deleted at once (shopping); `due_dates`, the items can bear a due date; what else an item bears beyond its name (a quantity) is a custom field
**Data**: one entry per item: its name, in `data` its due date `due_at` (declared only with `due_dates`), and in `state` its position (`ManualOrder`), `checked_at`, the instant it was checked, absent otherwise — unchecking erases it —, and `due_notified`, the due date already notified. The screen shows the unchecked items in the manual order, reordered by dragging, then, under a line, the checked ones in the order they were checked; "Uncheck all" acts as one batch. The tile checks without opening the tool (`ListTile`)
**Due dates**: a thing to do once before a moment (a fixed rhythm belongs to Messages). `ListDueScheduler` notifies once each past due date of an unchecked item and marks it in `due_notified`; an item marked and unchecked waits (the dot), the waiting conditions not knowing the time; `DueNotice` erases the mark when the due date it names changes. The screen shows the due date under the name, "Overdue" once past; the tile puts the overdue items first and counts them

### Questionnaire
**Use**: questions asked one per screen, on demand or at planned times
**Configuration**: the questions are the user's fields (`extra_fields`), the config's form naming them so (`getUserFieldsLabel`), each with its condition beside its definition, `ask_if` (« Only if », `userFieldNodes`, kept in `FieldDefinition.own`), absent for a question always asked; `schedule` (the invitations), `enabled`, `expiry` (`WaitingExpiry`: never, at the next invitation made, or after `expiry_delay`). Answering with the AI is a routine beside it, its message pointing to the questionnaire, opened as a conversation from its tile
**Data**: one entry per sitting, without a name, dated when it was filled: an invitation waits at its planned time, and filled (`complete`) takes the moment it was, its planned time kept in `state.planned_at` (`PlannedTime`, by which its scheduler finds a time already given); one filled without an invitation has its own date there, so that `planned_at` always says the moment the answers are about (`QuestionnaireToolType.START`); `state.status` (to_fill, filled, ignored, expired), `state.filled_at`. At each pass and each invitation made, `QuestionnaireScheduler` sets expired the entries to fill its `expiry` ends. `QuestionnaireScheduler` creates at each planned time the entry "to fill", the times come during an absence included (60 at most, those after the last already created), and a notification. `QuestionnaireService`: `complete`, `ignore`, `ignore_all`, `invite` (an invitation now, beside the schedule, dated now, told and emitted as a planned one: what a Task's step calls when something else than an hour should invite, docs/CORE.md, « Triggers »). The screen: "Fill in now" (nothing is written before the end), "To fill (n)" with "Ignore all", the history where an entry is read again and changed; the sitting of a planned entry stores each answer and resumes at the first question asked without an answer; one on demand is dated when it started. An entry's title, name and moment in relative terms, is computed on display. The tile: the number to fill, otherwise the last answer
**A question asked only if** (`QuestionnaireJudge`, operation `next`, the one judge of the screen and the AI): a condition on each question, never a jump, the list staying a list. Judged on arriving at the question, its sides the questions before it (`extra.<question>`), the moment the answers are about (`state.planned_at`, its time or its weekday, never `timestamp`, the moment of filling), and the app's data (a variable, a reading). False, or not knowing (an answer left empty, a reading without data), it skips the question; broken (what it reads gone), it is an error naming the question, never a skip. A question skipped is absent, as one left empty, and an answer whose question becomes skipped, after a return, is erased by `next` itself, in one write, so that an entry always follows one path; given the answers the screen holds (`answers`, planned or on demand), `next` judges on them, writes nothing and names it for the screen to drop. The screen never waits for an answer to be stored before the next question: a write also judges again the Paths and the conditions listening to the entry, so answers wait in `PendingAnswers`, written one write at a time, all of them before « Finish ». The entry being filled is left out of every reading its conditions make (`ExcludedEntry`): « not answered yet today » does not count its own answer. « Previous » goes back through the questions asked; a gauge shows the place reached in the list, and every sitting ends on the answers given, read again before « Finish », a condition or not. At the config's writing, a condition that reads a question placed after, itself or one removed is refused, named (`ROW_FIELDS`); an answer written to a question not asked is not: the condition says what is asked, not what is valid

### Session (Sequence)
**Use**: steps prepared in advance then done by following the screen, a timer or "Done" per step (intervals, pomodoro, yoga, routine, recipe); it guides, it measures nothing: the figures go into a Tracking
**Configuration**: `variant` (`SequenceVariants`), what makes the session: `steps`; `timer`, a single timer, `timer_duration` proposed at start; `media`, a sound or a video played whole from an entry chosen at start among those of `media_source` (a selection, its order and its count included), in its file field `media_field`, offered in that order, the one each with when this tool last played it, the one played last marked « Played last, on … » and the list opened at it. Touching an entry never starts it: a window shows its name, its medium's length, when it was played last and how many times, then the fields `media_shown` names (paths of the source's fields, in their order: an introduction, a position), and « Start » or back to the list; a linked medium the phone no longer has is said there, and nothing starts. `media_images`, an image field of the source, gives the step its images, shown while it plays as a step's are (the first large). Timer and medium have no steps to the user: each makes one step out of what is answered at start — the length, or the entry, its field followed as a step's file is —, after which everything runs as for steps; `start` and `complete` take that answer, `duration` or `entry`, the latter required for a medium. `programs`, several programs, one chosen at start: each `{"id", "name", "description", "values", "asked_fields", "steps"}`, `asked_fields` the user's fields its sessions fill in (absent, every field, one added later included; a list, those alone, empty allowed, a field taken out of the tool leaving it, `completeConfig`), shown wherever a session is filled with any field holding a value already (`SequenceVariants.shownFields`), the AI and an outside client refused another unless it holds a value (`refuseUserFields`), the storage one list of fields for the tool, `values` its values of the program fields the config defines (`program_fields`, field definitions named and checked as the user's fields are, a field taken out taking its values with it), `program_sort` the order they are offered in, by the columns of their rows in the view `playable` (`name`, `data.` and a program field, `SettingNode.Sort.view`; empty, the list's), `program_shown` the columns shown under each at start and before it starts, by their paths, its steps those of a session of `steps`, its `id` given from its name at the save and fixed (`completeConfig`), so that one program is written alone by the tool's update (`element`, `ConfigElements`) and the config is never sent back whole for a long cycle; « Which program? » lists them, each with when it was played last, a touch showing its description and its steps unrolled before « Start », each named with its block and its round (« Hold · Long bend 2 / 4 », `SequenceSteps.lineOf`), as the step to come and the notification of a session running name it; `start` and `complete` take `program`, required, and the session keeps it in `data.program`, its steps copied, so that a program changed or removed since leaves its history as it was. The view `playable` (`SequencePlayable`, docs/BRICKS.md « View »): one row per thing « Start » offers, without a date — each program by its id, its name and its values of the program fields as columns; each entry a medium is chosen among, by the entry's id, `data.entry` designating it; a single row, `session`, for steps or a timer —, which a reference (ROW) designates. The screen opened on one of its rows (`OpenAt.Row`, a schema's box linked to a program) opens « Start »'s window on it, its program or its entry shown at once, back leading to the list, one no longer offered said; a session of steps, which asks nothing, never starts from it and shows its page; opened on an entry (`OpenAt.Entry`), the session of the history it is. For `steps`: `steps`, steps and blocks (`kind`), two levels at most, the steps of a block within a block stored without `kind` (`SequencePlan`); a step: `name`, `instruction`, `images` and `media`, each a term of files (`SettingNode.Term` with a FILE `value`: images, or one sound or video): a fixed value the tool owns (`OwnedFiles`), or one entry's file field followed (`ConfigTerms`), read when a session starts (`SequenceMedia`) and kept with its run, where it came from noted with each step (`source`, a name or « Source deleted », which stays, and `source_entry`, the entry's field designated); `length` (`none`, no time of its own; `fixed`, its `duration`; `media`, its sound or video's, ended by hand when there is nothing to play) and `auto_next`, whether the next step then comes by itself or the stopwatch goes on in overtime until « Done » (`StepLength`, the run's `StepEnd` following from both); a step with no time of its own that would pass by itself is refused (`refuseConfig`); the sound plays from the service that runs the session, screen on or off (`SequenceAudio`), the video on the session's screen, both following the step's clock, paused with the session, in a block `skip_last_round`; a block: `name`, `repeat`, `steps`. `step_signal`, `countdown`, `voice`; `schedule`, `enabled` Whatever the variant, `background_enabled` offers a background sound at launch, proposing `background_files` (a linked FILE field of sounds), `background_shuffle`, `background_loop` and `background_volume`, which the window before the start shows filled in, for that session alone. Linked files only: a file of the app has one owner, and each session would get a whole copy of the background (TODO, « Retenir un fichier sans le posséder »). A file missing from the phone is said in the field, never replaced, and does not stop the launch.
**Data**: one entry per session, without a name, dated at its start or when it was marked done: a planned one waits at its planned time, and started or done (`complete` without a time) takes that moment, its planned time kept in `state.planned_at` (`PlannedTime`, by which its scheduler finds a time already given); `state`: `status` (planned, running, to_finish, done, stopped, ignored, expired: planned, never started, ended by the config's `expiry`, `WaitingExpiry`, at each pass of `SequenceScheduler` and each session planned), `started_at`, `ended_at`, and while it runs `run` (`SequenceRun`: the unfolded course copied at the start, the steps left, the times on the session's clock, stopped during a pause); `data`, once over: `duration`, `paused`, `steps_done`, `steps_skipped`, `steps_not_done`, and `steps`, its steps as they ran (`SequenceSteps`: name, round, state, time, the timer planned beside it, `source` and `source_entry`), written by its operations alone (`systemWritten`). Removing a step from the config touches no entry. `SequenceService`: for the screen and the AI `complete` (a session done without the screen: the planned one `id`, or an unplanned one at the time given), `correct` (a finished session: time, duration, and the state of each step, `step_statuses`, for a session that keeps its steps, the counts following from them; the counts themselves, their sum kept, for a session finished before, `SequenceCorrection`; the state follows; from the screen, the user's fields under `extra`), `ignore`, `ignore_all`; for the screen and the notification only `start`, the gestures (`done`, `skip`, `back`, `restart`, `pause`, `resume`, `extend`, `stop`, `resume_interrupted`), computed by `SequenceGestures`, and `finish`. The last step passed or the session stopped, it is written whole and waits `to_finish` (the dot) for "Finish the session" (`finish`, the user's fields under `extra`), which sets it done or stopped as its steps say: a ritual, with or without user fields; until then no session starts in the app. `complete` and the AI write a session done at once. `SequenceRunService`, a foreground service (`specialUse`) under a wake lock, runs it with the screen off: the signals (`SequenceSounds`, three marimba notes, the vibration, Android's voice), the timers passed, its notification with "Done" and "Pause", left once the session is over as "Session over", which opens the tool, until it is finished. A single session running or to finish in the app. `SequenceScheduler` creates the planned sessions as a questionnaire's invitations; `plan` plans one now, beside the schedule, as `invite` does. The screen: the running session (the step, its round, its time, its instruction, its images, the first large, the others small, each opened whole, the next, the gestures, the screen kept on; the gestures follow the step, never the variant: no « Skip », « Back » nor place in the course for a session of one step, no « Extend » for a step lasting its medium, `by_medium`, after which there is only silence), a session interrupted with the app to resume or stop, a session over to finish (its length and steps, the user's fields, "Finish the session"), or "Start", the planned sessions with "Done" and "Ignore", the course (a step's first image small at its line's end) and the history, in which a session opens to be corrected, the user's fields included. The tile: its button first, « Start », which asks what the variant asks as the page does (`LaunchDialog`) then opens the page on the session started, or, during a session or one to finish, the one that opens the page; then the current step and its time, the session to finish, the planned session, the next or the last; as body the latest sessions A session started with a background owns its links in `data.background`, with its three settings; `SequenceBackground`, followed by the service, plays them on their own position: across the steps, paused with the session, on with the screen off, in and out by a 3 s fade, one file after another (looping, a single file loops on itself, several start again once all played; shuffled, a new order each round that never begins with the file just finished), a file it cannot read skipped, the session going on without a background if none can be read; its volume is a share of the phone's media volume, also set on the session's screen; a video no longer takes the audio focus, so as not to cut it. The entry keeps the files chosen, not those played; after an interruption the background starts its list again, nothing being written while it plays.

### Agenda
**Use**: what takes place at a time and passes by itself (an appointment, a birthday, holidays), with nothing to check: neither a List's due date, nor a Messages reminder, nor a Tracking's thing done
**Configuration**: `reminders` and `all_day_reminders`, Instants relative to the start of an event (`SettingNode.Instants`, the edge `SAME` and the time as edge included); `series`, each a key given at its creation (`completeConfig`), a name, a schedule (`ScheduleSettings`), a duration or `all_day` and `days`
**Data**: one entry per event, its `timestamp` its start (for a whole day, the start of the app's day on its first date, where `settleEntries` puts it back whatever time is written); `data`: `duration`, or `all_day` and `days`, never together (`refuseEntry`); `state`: `status` (planned, cancelled, removed), a starting status of the core (`EntryStart`), changed by `agenda.cancel`, `agenda.remove` (a series occurrence only) and `agenda.restore`; `agenda.repeat` (an event of its own and a schedule) makes it the first occurrence of a new series of its name and duration: the event marked first with the series' key, then the series written, which gives the times after it (after its last day for a whole day), the mark taken back if the series is refused; `series` and `series_at` for an occurrence; `reminded_until` and `reminded_for`. A series occurrence is not deleted (`refuseDelete`). `AgendaScheduler` gives each series' occurrences 90 days ahead, the next one always, after the last given, and sends the reminders due, late too as long as the event is not over; its next reminder wakes the app (`nextAction`). A series' schedule changed deletes its occurrences to come, which the series gives again (`entriesRemovedByConfig`, the confirmation of the config change); a name, a duration or days changed go down to those that still had the former value (`entriesUpdatedByConfig`). The screen: Upcoming, Day, Week or Month (`SinglePeriodSelector`), the events per day, "Withdrawn (n)" folded; "+" creates an event or, with "Repeats", a series; an event's sheet, "Repeats" on an event of its own, and for an occurrence, "Edit the series". The tile: the next event, then those to come, seven days in FULL

### Study
**Use**: learn and not forget by spaced repetition: questions the app corrects, texts and images with parts hidden, or the rows of another tool as flashcards; each thing asked comes back on its own, just before being forgotten
**Configuration**: `content`, where the questions come from, chosen at the creation (changing it deletes every entry): `written`, in the tool; `lines`, the rows of another: `source` (an Entry selection without a period), `directions` (each a key given at its creation, a name, its `front` and `back` fields among the source's), `one_direction_after_another`. `filter_fields`, the fields that each make a series of filter tiles: the user's, or the source's, of the types `OptionValues.offers` (a choice, a yes/no, a scale, a short text). `shortcuts`, choices of tiles kept under a name (`name`, `values` by field path, `directions`), written from the page. `new_per_day`, `new_order` (a Sort of the rows' fields, `SettingNode.Sort.rowField`; empty, the order added), `reviews_per_day`, `desired_retention`. The user's fields go with `written` alone (`userFieldsShownWith`)
**Data**: one entry per thing to review, without a date. Written here (`StudyQuestions`, its declaration an entry's `structure`, docs/DATA.md): `data.type` says which of three: `questions`, with an optional `context` and questions each answered in exactly one way — `field` with its `answer` (a short text with `accepted`, a free text, a number with `tolerance`, a scale, one option or several with `scoring`, `pick` and `option_notes`, an order, a zone of an image), `pairs` with `extra_right`, or `back`, nothing to fill in —; `text_holes`, `segments` some of which are holes; `image_holes`, an `image` and its `zones`, each with what it hides; `others` says whether the others are hidden while one is asked (by default for an image). Each question, hole or zone is an item, with an id given by the app and kept: rewritten without it, it finds it again by its text (`completed`). A row of another tool: `source_entry` and `direction`, the entry made by the app at the first answer or report, gone with its last one undone
**The journal**: `state.reviews`, an answer each (`item`, `at`, `answer`, `rating`, the FSRS state it left), and `state.reports` (`item`, `at`, `note`), the app's alone (`stateByApp`) and out of the history's check (`StateField.journal`); the calendar of a card is the state of its last answer, no count stored. `state.last_rating` and `state.reported` are drawn from the two lists at each of their writes (`StudyJournal.derived`), for a filter or a trigger to compare. An item removed takes its answers, one changed, or what it shares, its report
**Who judges** (`StudyJudge`): the app, all forms but a free text and a back; wrong or right in part is AGAIN, right is rated HARD, GOOD or EASY by the person, who may say they were right (`was_right`) and have a typed answer accepted from then on (`accept`). Never an AI
**Operations** (`StudyService`): `due` (the cards of a choice of tiles, or of a `shortcut`, by a `rule`: what the day asks, all, or so many at random), `counts` (what the page shows, each tile with what touching it would give), `review`, `undo`, `report`, `resolve`, `accept`. `StudyDue` says what the day asks: due from the start of the day of their due date or failed, the new ones in their order, the caps in cards across the whole tool whatever the tiles, two directions of a row never on the same day (the questions of one entry are not sisters), one direction after the other (learnt = a stability of at least 7 days), a card reported out of everything. `Fsrs`: FSRS-6 ported from py-fsrs 6.3.2, without learning steps or fuzz, tested against its suites (`FsrsTest`, `scripts/make_fsrs_reference.py`)
**Screens**: the page, its shortcuts (a touch starts, a long press deletes), its series of tiles (those of a series add up, the series narrow each other, nothing chosen takes everything), « Review N cards », another session (all, at random, a timer, the correction at the end), the cards reported, the questions written and their editor (`StudyEntryEditor`; a text's holes by `StudyHoles`). The session (`StudySession`, `SessionState`, kept in memory while the app lives): a failed card comes back after three cards and a minute, but in one corrected at its end; its score, at the end and not kept, counts the first answer to each card. The tile: what is left for the day and the cards reported, a line per shortcut then per tile of the first series, the dot counted by the tool (`countWaiting`)
**Views** (core/views): `cards`, one row per card, those never answered included, those of rows gone left out: what designates it (`entry` and `item`, or `line` and `direction`), `groups` (its tiles' values as one text), `new`, `due`, `acquired`, `due_at`, `started`, `last_rating`, `reviews`, `reported`; no period. `reviews`, one row per answer, dated: what designates its card, `answer` as a text, `rating`, `stability`, `difficulty`, `due`. What reads them hears the tool's answers (`tools_read`), not a change of its source.
**Why so**: one tool for every review, the Flashcards widened, rather than a Quiz beside it (two sessions and two spaced repetitions to keep); named Study, Flashcards not saying multiple-choice questions and Quiz not saying vocabulary. Questions written in the tool are entries, not a config (2,000 questions, a config of megabytes) nor a field type of Records (two tools to make and link for questions that exist only to be reviewed); written and rows of another tool never mixed in one instance, the filter tiles and the new ones' order then bearing on different fields. Filter tiles rather than decks written in the config: 30 subjects asked for 30 decks, and a new subject did not appear by itself. An image's zones each make a card, the entry not saying which is asked, so that a book page or a slide becomes questions untouched; the others hidden by default there, reading « right ventricle » nearly giving « left ventricle ». A text's holes are segments, never brackets read in the text (a « [sic] » would become a hole). An IMAGE_ZONE's value is the zone touched, never the point (two touches on a knee would be two values). Every answer counts for the spacing, a mock exam's included: a question failed on Saturday must not wait three weeks. A session's score is not kept, a `sessions` view being addable later. Left out: staged clinical cases and script concordance tests, the medical exam's own (a line per stage gets round the first).

### Statistics
**Use**: learn what goes with what matters to the user among a few data the other tools keep, then check it by an experiment, a link observed being no cause. It knows no other tool type: everything is read through the core's bricks (a Reading, a variable, a tool's fields and views, a Reference followed to its target). No AI inside it: a conversation or a routine reads what it shows and writes its questions
**Configuration**: `followed`, each a key given at its creation (`completeConfig`) by which the questions name it, a `name`, a `term` (a Reading, which reads the line when it has no period of its own, or a variable) and `when_empty`, what a step without a value is worth (`Followed.Empty`): `unknown` (left out), `zero`, `last` (until `limit_days`), `value` (`normal_value`, only the departures being noted). `period`, how far back the steps go (the last year at the creation). `notify`, and the event of a draw (`EventPoints`, its values `label` and `number`, `eventValues`). `refuseConfig` reads each data, refuses one that reads itself, and one a question still names
**The table** (`Tables`, computed at each reading, stored nowhere): a column per data, a line per day, week or month over (a step without a value worth what its data says, from the data's first entry on), per window opened or closed by an entry of one of the data (two Instants relative to the moment, a slice of hours), per entry of a tool, or per entry designated by a Reference field (what the entries designating it give, reduced, each counted once). Several questions of one operation read each data once (`ReadingScope`)
**Data**: one entry per question (`Question`, its declaration an entry's `structure`): `type` `summary` (one data: counts, mean, median, middle half, extremes, bars; shares for groups), `link` (`varies`, cut at `threshold` or before / after `since_date`, `measured`, `lag`, `context`, `found_among`), `around` (a target against every other data, the same step and the one before, ranked by strength), `experiment`. `varies` may be the calendar's (`weekday`, `month`, `date`), shown without a verdict. `state`, the app's alone (`stateByApp`): `frozen` (the answer kept as it was, `statistics.freeze`), and for an experiment `status`, `draws` and `verdict`. What a question asks is fixed while frozen or once drawn (`refuseChange`)
**The computation** (`Links`, `Chance`, pure and tested by `LinksTest`): the gap between the highest and the lowest group mean, or a slope (`core/fitting/Fit`, shared with the Chart); what chance gives of it by moving one series against the other over every shift when the lines follow one another in time, by shuffling them otherwise; at equal context, each line freed of its context group's mean first. Clear under 5 % (`Chance.THRESHOLD`). Among many links (`around`, or a link opened from it), a link is clear only if it beats the strongest of each move. Strength is the gap brought to the target's usual variation (strong from 0.8, medium from 0.5)
**Experiments** (`Experiments`): two sides with their followed conditions (the Condition brick on the line's data), a number of draws, by day at an hour (`StatisticsScheduler`, which wakes the app for the next one, `nextAction`; a day the phone was off all day is not drawn), by occasion (`statistics.draw`, the tile's gesture), or by element (every element at once, half on each side). Each draw is chosen one at a time from what is left of a half-and-half list (`Links.nextDraw`): nothing to come is written anywhere. While it goes on, its progress alone; once its last line is over, a verdict once, by drawing again thousands of times, each line counted on the side drawn, the share followed said
**Operations** (`StatisticsService`): `overview` (what the page shows: questions with their one-line answer, data followed each summed up, the lines offered), `answer`, `ask` (an answer without keeping anything), `freeze`, `unfreeze`, `draw`, `abandon`. A question is kept by an ordinary create
**Screens**: the page (experiments going on, questions kept, data followed); a question built from a data (its summary, « with… » another, « what goes with it »), each step already showing its answer, kept or changed in the full form (`QuestionForm`); a link's page (groups or slope, gap and word, chance in words, the context, the drawing in columns or as a cloud with its line, the proof, « Check by an experiment »). The tile: the draw of the day when an experiment goes on, otherwise the answer of the question marked `on_tile`
**Views** (core/views): `days`, `weeks`, `months`, a row per step over, each data under `data.<key>`, a period with a start; `draws`, a row per draw made (`experiment`, `label`, `number`, `element`).
**Why so**: a list ranks by strength, not by chance, which would put a weak link on many days before a strong one on few, when « strong, not clear » is what deserves an experiment. A link is shown in words, « clear » or « not clear », with chance in a sentence beside (« A gap at least as large comes 2 times in 100 by chance »): « p = 0.02 » is often misread, the word alone hides that 4.9 % and 5.1 % are nearly the same. Chance by moving one series against the other keeps each series' own rhythms with no length written in; simulated on 98 invented days, « clear » at 5 % without then with the right context: the weekend alone 21 % then 4 %, every other week 19 % then 4 %, holidays 32 % then 4 %, a real effect of 0.8 95 % then 93 % (rejected: shuffling the days one by one, 66 % for the weekend alone; blocks of a length drawn from the data, Politis and White, 66 % too; whole weeks, 66 % for every other week). Among many links, beating the strongest of each move: with ten data (18 links) and no real link, at least one false « clear » in 50 % of lists at a single link's threshold, 4 % so (98 days); a real effect of 0.8 clear in 62 % of cases over 98 days. Against the calendar (weekday, month, date) it shows without judging: a shift lands Mondays back on Mondays, and a computation for each would be as many special cases. A window may end at the moment rather than begin there, so that both groups come from real notes; rejected, control windows invented on days without, often empty. An experiment draws from a half-and-half list, not heads or tails each morning, which gives about one time in ten a group of 10 days or fewer out of 30; its verdict comes once, at the end, never extended (not clear: a new experiment from zero), each line counted on the side drawn even when not followed, the rate of following shown. Out of reach: several causes at once (multiple regression), a verdict during an experiment (sequential plans), a value of the tool read by a variable or a readout (a gap watched pushes to conclude too early).

### Records
**Use**: records made of the user's fields, each found again by its name (the foods and their calories, which a meal's REFERENCE reads)
**Configuration**: the columns are the user's fields (`extra_fields`); `table_columns`, how many of them the table shows after the name (2 by default); `name_length`, how long a name may be, a text field's `SHORT` (60, by default), `MEDIUM` (250) or `LONG` (1,500), which the entry schema reads (`EntryFields.nameLength`): the core's setting `NameLength`, which a List takes too
**Data**: one entry per record: its name, required and unique in the tool ignoring case and the spaces around (`EntryFields.nameUnique`: `ToolDataService` refuses a duplicate in its transaction naming the existing record, a filter on `name` compares the same way), no date, `data` empty. The screen (`StructuredScreen`): a table in the order of the config's `default_sort` (the Sort brick, `SettingNode.Sort`, checked by `refuseConfig`; the name A to Z without it), sorted for the visit by several keys in the filter header (`SortSetting`) or by one column through its header, sorted by a system date (`created_at`, `updated_at`) each sheet saying it under its name, its name cut at three lines, a record's screen headed by its whole name, which the page's title may cut, where a swipe or the buttons at its top lead to the neighbours, a filter header common to both (search, filters, sort) folded into a line that sums them up with the position, kept for the length of the visit; a record is changed whole and written at once, a new one nothing before "Save". The tile counts the records

### Note
**Use**: a title and free content
**Configuration**: template, categories

### Message
**Use**: a notification message and its sends
**Configuration**: common title and body, priority, recurrence, days of advance creation, validity window
**Data**: one entry per send (`pending`, `sent`, `expired`, `cancelled`), holding the part written for that day and, once gone, the common part copied

## Tiles

The tools of a group's section are laid on a grid of four columns of square cells (`SectionTiles`), with its variables, routines, Tasks and readouts among them, whose side the theme gives according to the width available (`gridCellPx`: a quarter, the grid at most 480 dp wide, in the default theme). Each tool sits there at `grid_x`/`grid_y` (`tool_instances`), placed by `SectionGrid` and `Grid`. Its tile is its look's (`Looks`, docs/BRICKS.md « Look »), which its config always holds:

- **Its size** (`tile_size`, `TileSize`): the cells of its frame, stored `<width>x<height>` or `4xcontent`, the whole width, as tall as its content. A thing's tile — a tool's, a variable's, a routine's, a Task's, a readout's — takes the whole width, half of it, or a quarter one or two rows high (`TileLayouts.thingTakes`); a zone's any of `1x1` … `4x10` and `4xcontent`.
- **What it shows** (`tile_show`, `TileShow`): four choices the app lays on the cells (`TileShow.lay`): the icon (`icon`: none, alone, its name or its short value under it), what goes with it, its second place (`with`: nothing, its name, its short value, its second cell — its gesture's button, or a state that is not its short value —; without an icon, its name or its short value alone) beside it or under it (`with_place`), its content (`content`: nothing, its summary, its body, both); the gesture its button plays (`gesture`, its type's first when left out) and a variable's value shown (`value`). The rule: the icon and what goes with it at the top left, in a row or in a column of two rows; a column with two columns on its right leaves the content the whole of them, its summary on their first row and its body under it; any other head leaves its summary beside it where two cells are left on the row, under it otherwise, its body under that; where a row is left for one of the two only, the type's priority decides (`TileSummary`); what stays empty is shared, a part alone on its row taking its width, the last part with no body under it stretching down. One cell wide, a thing's tile ignores its choices: its icon alone, or its icon and its second cell on two rows. A new thing takes its icon, its name beside it, its summary and its body, as far as it has them (`LookSpec.defaultShow`). Its config sets them with `ThingTileEditor`.
- **What a type offers** (`ToolConfigSettings.offer`, `TileOffer`): its summary and its priority (`ToolTypeContract.tileSummary`: `SUMMARY_FIRST` by default; `BODY_FIRST`, the Chart and the Path, which keep their body where a row is left for one only; `NONE`, the Schema), its body (every type), its second cell (`tileSecond`), its gestures, its short value (`tileValue`, `ToolTile.Value`: a Tracking's last value, a List's elements left, a Questionnaire's passings to fill, a Study tool's cards of the day, Messages' unread; nothing shown when there is nothing to say, the cell left empty).

A readout's summary is its core, its body its whole sentence. What each part shows comes from its tool type (`ToolTile`): the summary where the tile shows a body, the glance (`Glance`) where it does not, on as many lines as its part holds; the body in the room of its cells (`TileSize.Room`), as tall as its content when it grows (in `4xcontent`: what lies under it moves down); the second cell, a state (`Second`) or a gesture the core draws (`Gesture`, docs/BRICKS.md « Gesture »). `UI.LookCard` lays the parts (`TilePartsLayout`, rows and columns in bands of equal size, `TileBands`); the theme draws the frame by its form (`TileForm`: in icons when every part shown is an icon or a pair, minimal 2×1, with text otherwise). In one column (Settings › Interface), a tile 1 or 2 wide is drawn twice as wide, its parts with it; a wider one stacks its parts in their reading order, each 2 wide or more across the whole width (`TileLayouts.oneColumn`).

Behind and in front of its parts, a tile may lay a background of images (docs/BACKGROUNDS.md), the same for every kind of tile, set on a page of its config.

A fixed height is a fixed box: the tile fills its cells whatever its parts show. Nothing scrolls in a tile: what does not fit is the tool type's business. A touchable element of a part does its action, a touch elsewhere opens the tool (or the entry that waits), a long press its config; in editing, a touch selects. Changing a tool's size moves down what its tile covers.

## JSON Schema V3 validation

Unified validation for all tool types through SchemaValidator.

### Standard API
- ToolType fetched through ToolTypeManager.getToolType()
- Schema of a tool's entries: `BaseSchemas.getEntrySchema` (user fields included); config schema: `ToolConfigSettings.schema`
- The services validate every write (`ToolDataService`, `ToolInstanceService`)
- Result handling: isValid and errorMessage translated automatically

### Validation service pattern
The service's execute() validates automatically through the ToolType, then returns OperationResult.error() if validation fails.

### Configuration screen pattern
- States for the form's fields
- Optional real-time validation with remember(dependencies)
- Automatic toast for errors through a LaunchedEffect
- FormActions with the SAVE button enabled according to validation

## BaseSchemas and configuration

### Common settings (`ToolConfigSettings`)
- **name**: the instance's name
- **description**: description
- **tile_size**: the size of its tile (`TileSize`: `1x1` … `4x10`, `4xcontent`)
- **tile_show**: what its tile shows (`TileShow`, « Tiles » above)
- **validate_data**: "Protect this tool's data", the AI of the conversation and of the connector asks before writing its entries (default: no); its config is kept by its zone's protection (`docs/AI.md`, « Levels »), and only a person changes either one (`Protections`)

### always_send field (Level 2 AI)
```kotlin
"always_send": {
    "type": "boolean",
    "default": false,
    "description": "Always send the data to the AI (Level 2)"
}
```

**Use**: if `always_send = true`, the data of this tool instance is included systematically in Level 2 of the AI prompts, as permanent context.

**UI**: a common setting, declared in `ToolConfigSettings`.

## Robust parsing patterns

### The services return objects
`tool_data.*` returns `data` and `custom_fields` as a `Map`, and `tools.*` takes and returns `config` as an object — never as a string. JSON serialisation lives only at the edge of the database, where `tool_instances.config_json` keeps its name because the column does hold a string. A caller reads its keys directly, without parsing or try/catch.

### LaunchedEffect with complete dependencies
Include ALL the variables checked in the scope as dependencies to avoid stale states.

## Extension rules

### Pure discovery
- No hardcoded import in the Core
- Automatic registration through ToolTypeScanner
- Service and DAO discovered dynamically

### Consistency patterns
- Unified validation through SchemaValidator
- JSON configuration with a schema
- Event sourcing for all changes

### Interface contracts
- ToolTypeContract declares its fields and settings; the schemas are generated from them
- ExecutableService for the business logic
- SchemaValidator for UI/Service validation

---

*The tools architecture guarantees extensibility without changing the Core, and consistent patterns.*
