# The user's journey — design

Designed 2026-10-08. What a person discovering the app sees, from the README to their first tools, then to the AI and the routines. The aimed public: a curious person who arrives through F-Droid or GitHub, at ease with a phone, not a developer, without an API key. The AI makes the app smooth and is part of the journey, but it is not asked for before there is something to give it.

## The promise

They open the README, the F-Droid listing and the home screen, in this order:

1. Follow what matters (sport, meals, tasks, mood) with tools you assemble yourself, and an AI that can read them, fill them in and set them with you.
2. The example: you note your meals, and the app draws from them the day's calories, compares them to a target and draws them in a chart.

The AI that acts with the same gestures as the user, which sets the app apart, comes next: up front, it only speaks to those who have already understood the rest.

## The README

- `README.md` in English, `README.fr.md` in French, each linked to the other on the first line. The French is written first, the English is its translation.
- Plan, in the order of the questions of whoever discovers the app:
  1. Header: icon, name, the promise and its example.
  2. Three or four screenshots side by side: the home screen, a zone of the demo, a chart, a conversation with the AI.
  3. What you can do, in four short blocks: Note (the tool types, one line each), Connect (variables, paths, charts), With an AI (it reads, fills in, sets, asks for your approval, runs on a schedule; your key; Claude connected from outside through the connector), To your taste (zones, layout, themes).
  4. Start: install, then the demo and the Guide at the first launch.
  5. Your data: everything stays on the phone, nothing leaves except to the chosen AI provider when one talks to it or a routine runs, no telemetry, backup and export.
  6. Project state: version, active development, minimal Android, languages.
  7. For developers: a paragraph, the link to `docs/reference.md`, `./run`.
  8. Licence: GPL-3.0.
- Out of the README: the three principles up front (their content passes into 1 and 3) and the technical list, which `docs/` already carries.
- The screenshots live in `fastlane/metadata/android/en-US/images/phoneScreenshots/`, where F-Droid expects them: the listing and the README share the same images. Made by hand; screenshots generated without a phone (Roborazzi) the day they go stale too fast.
- Generated blocks: the version (`versionName`), the tool types (name and description of one line, drawn from their texts in each language), the AI providers, the themes, the languages and the minimal Android (`minSdk`). A script (`scripts/make_readme.py`) fills them between comments (`<!-- tools -->` … `<!-- /tools -->`); `./run test` checks that they are up to date and fails otherwise, without ever rewriting the README. No badge.

## The first launch

After the demo's installation, one screen, once only: the icon and the name, the promise, a line about the demo (Camille's life, where everything may be touched), and two buttons:

- « Visit the app with Camille » launches the visit's first episode;
- « Start with an empty app » removes the demo and no longer installs it at each update (Settings › Demo puts both back), then a brief message says where the Guide is.

No slideshow, nothing about the AI.

## The words

- A **chapter** of the Guide: an introduction, steps, a conclusion. A chapter that has steps to do is a **tutorial**.
- A **step**: a goal, an explanation, a target screen, what it waits for.
- The **path**: the gestures that lead to the target screen, from the open screen (band) or from the home screen (Guide).

## The language

That of every text the user reads: `docs/WRITING.md`.

## The start of a tutorial

A tutorial that starts at its first step (from the home screen, from a tutorial's end, from a chapter, from "Start again") opens a dialog: its title, its introduction, and the band shown ("it gives the step to do, and unfolds on a touch to explain it"). "Let's go"; "Later" hides the tutorial and says where it waits. A resumption does not open it.

## The band

Laid above all the screens, at the bottom, in the place `LongOperationBar` holds for a long operation.

- Folded, two lines and an arrow: the tutorial's title; "2/3 · Touch the + beside a food". The arrow says it unfolds; the whole band is touched.
- Unfolded, in addition: the step's explanation; the path from the open screen ("From here: open the zone Running", or "You are in Kitchen: go back to the home screen"); "Stop for now".
- No button that takes to the screen: the person does the gestures themselves. A button that cannot be found in use may blink, case by case.
- A done step ticks itself, the next one takes its place.

## The path

Each kind of screen of the stack knows its parent and the sentence that leads there (a zone: the home screen, "open the zone {name}"; a tool: its zone, "touch {name}"; the AI providers: the Settings). From the open screen, the path goes back up to the screen common with the target, then back down, one sentence per screen. In the Guide, it always starts from the home screen ("Home › Demo › Running › Runs › +"). The same data for both. In a screen, a button is named as it looks: "the gear at the top right".

## The steps

Three kinds:

- **go**: done when the target screen is at the top of the stack;
- **do**: done when the expected operation passes through the dispatcher, with its origin (`currentOrigin()`) — `tool_data.create` on a tool, of user origin; "ask the AI to create a tool" waits for `tools.create` of AI origin, and does not tick if the user creates it themselves; or when the user sends the AI the expected message, which goes through `AIOrchestrator`, not the dispatcher (`SentMessages`): any message (`"await": {"message": "any"}`), or one carrying a pointer to a tool (`"pointer_tool"`);
- **read**: an explanation and "Next".

A step waits for an operation done while it is underway, not a state already there. It can target what a previous step created.

A step is written as data, not code. A check of `./run test` verifies that each expected operation exists in the service registry and each target screen in the stack.

## The Guide

- A page, opened by a fixed icon at the top of the home screen (`book-open`). It reads in a single scroll, in parts (`GuidePart`): « The visit », seven episodes whose chapters are numbered and form the journey; « What you can do », the wishes; « The manual »; « The tools », one chapter per tool type.
- Each chapter has the same line in all the parts: icon, title, duration, state ("To do", "Step 3 of 6", "Done"). Open, it reads whole (all its steps, paths from the home screen), with "Start" if it has steps to do and "Start again" if it is finished. A chapter without steps (a wish, a page of the manual, a tool's) is "To read" until "I have read this page" at its end makes it "Read"; "I want to read it again" takes the mark back.
- Nothing is locked: every chapter opens at any time.
- While a journey tutorial is proposed and not done, or a tutorial is hidden in progress, the Guide's icon carries `WaitingMark`'s dot.

## The visit

Seven episodes of about two minutes in the demo, none needing an AI. Each has one gesture to do and stands on its own; the texts say what the reader does, then what the app did with it.

1. **Record one of Camille's meals** (Kitchen): a shortcut touched, the day's calories go up.
2. **Lighten Camille's training** (Studio, then Running): 3 hours of work recorded, the Task Ease off records a light pace, Running expects 15 km rather than 25 and turns green. The demo guarantees it whatever the day of the install (`DemoStoryTest`, `DemoDataTest`).
3. **Find out what lightened it** (Studio): the hidden tiles, the Task and its last run.
4. **Look after a forgotten plant** (Balcony): a pale brick of a Path noted, its colour back.
5. **Look for what helps Camille sleep** (Me): two questions of the Statistics, one clear and one not.
6. **Read one of Giulia's lessons** (Rome): the run the demo installs already made, an AI's work read without having one.
7. **Choose what you want to do**: the Guide's wishes.

## The wishes

A wish is a page to read, without a band: what it brings, with Camille's example; a button that opens this example (`see` in `chapters.json`); five steps at most to do it oneself, the buttons by their exact names; a few other subjects. Without the demo, the page still reads, and its button offers to reinstall it.

## The manual

It says what no screen says alone. A setting explains itself on its screen, behind a « ? » (`docs/UI.md`, « Help »), and no chapter lists settings.

- Tutorials: Using an AI (a provider, its cost, a first message, a pointer, what it may change, an identity), Keep your data safe, Link an AI on your computer, If something goes wrong.
- Texts: dates that move by themselves, what the AI may do, more details (the field types), a calculation, a condition, an internet service.
- A tool type's chapter answers three questions: what it is for, when to choose something else, where to see it at Camille's.

## The flow

- The end of an episode opens a window that says, in whole sentences, that it is over, what the reader has just done and seen, then the next episode's name and length: « Continue the visit », « Carry on later ». Starting or continuing an episode comes back to the home screen, where its first step begins.
- After the last, « Open the Guide » opens the page at the wishes. A tutorial of the manual ends on its own, without a next one.
- « Carry on later » says where the rest is: "in the Guide, with the book at the top of the home screen".

## The demo

- At the launch of a tutorial that needs it, if it is absent: reinstall it in one button, or skip its steps. No version without the demo of these steps.
- The dialog that removes it names the tutorials that use it, says that their steps in the demo will be skipped, and that it reinstalls from Settings › Demo.
- In the Guide, while it is absent, a chapter that needs it carries "Requires the demo" and "Reinstall".
- A chapter needs the demo if one of its steps, or the place it shows, is in the demo: deduced, never declared.
- No demo tool is marked "Always send to the AI" (`always_send`): its data would go out in every prompt of whoever installs it, at their expense and without their having chosen it. The setting shows in a tutorial, on a user's tool. `DemoContentTest` checks it (decided 2026-10-17).

## The progress

In the app's settings: for each chapter, the step underway or "Done"; the band hidden or not. It survives the updates and the demo's reinstallation, leaves with the backup, disappears at the reset. A chapter an update took away is forgotten (`GuideProgress.only`). "Start again" per chapter, no global reset.

## Where it lives

- The chapters: `assets/guide/chapters.json`, one step per object (kind, address of the place, expected operation with its origin and its parameters, what it keeps). One chapter per tool type is added in the The tools part, drawn from the tool's name, `tagline` and `guide_text`.
- The texts: `core/strings/sources/guide.xml` and `guide-fr.xml`, named after the chapter and the step; a tool chapter's, `guide_text`, in the tool's texts, beside `usage` and `guide_screen`, which the AI alone reads.
- A page to read has no steps: `"text": true` in `chapters.json`, its body `guide_<chapter>_body`, written in the same formatting; `see`, the place its button opens. A new one comes with the feature it explains.
- Their formatting (`Markup`, shown by `MarkupText`), a bit of Markdown: `## ` a subtitle, `- ` a list line, `{nom}` at the head of a list line the Lucide icon of the button it names, never elsewhere; short sentences under subtitles rather than blocks. `scripts/check_guide.py` checks it. A tutorial's steps come under a title tile with its icon.
- The engine: `core/guide/Guide.kt`, which listens to the successful operations asked from outside (`PassedOperations`, emitted by the coordinator) and the stack; the progress in the settings category `guide`.
- The check: `scripts/check_guide.py`, in `./run test`.
