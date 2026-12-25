**English** · [Français](README.fr.md)

# Treelune

**Every tracking app does one thing, its own way. Treelune gives you the pieces, and you build the one you need.**

A tracker, a journal, a list, records, a path, a chart, flashcards, a calendar… Each piece is set up your way, and they all fit together. What you note once is used everywhere: counted, compared, charted, reviewed.

- The vocabulary list becomes a flashcard deck.
- Meals draw on food records, and the day's calories add up by themselves.
- Work hours split by client, ready for the invoice.
- Each run moves the training programme forward, and a curve shows how far you've come.
- Each evening's mood colours a calendar, month after month.

A free and open source Android app, with no account and no ads. The data stays on the phone.

The site, with the app at work: [treelune.app](https://treelune.app)

Treelune is still young, and has been tried on only a few phones. To get a problem fixed, report it from Settings › Report a bug.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="">
</p>

## The pieces

### Zones and tools

Each part of your life becomes a **zone**: training, a project, a vegetable patch, a language, and whatever else you want to add. In each zone, you place the **tools** you need. Whatever you note in a tool, a weigh-in, a meal, a journal page, is one of its **entries**. The tool types:

<!-- tools -->
- **Tracking** — Numbers, ratings, choices or timed durations, noted as they come, such as weight, sleep, mood or glasses of water
- **Notes** — Notes, each with its title, kept where they belong
- **Journal** — A dated diary, for writing about your days
- **Messages** — Reminders and notifications that arrive at the times you choose
- **List** — What is left to do, checked off as it is done, with due dates if you want
- **Records** — The fields you choose, each record found by its name, for foods, books, plants or anything else
- **Questionnaire** — Questions the app asks you one by one, when you want or at a planned time
- **Chart** — Your entries drawn as lines, bars, pies or calendars
- **Session** — Steps you follow on screen, with a timer and a sound at each change, such as a workout or a recipe
- **Calendar** — Your appointments and events, with reminders
- **Study** — Cards and questions the app corrects, and asks again just before you forget the answer
- **Schema** — A drawing with boxes and arrows, to show an organisation or steps
- **Path** — Where you stand in something that moves forward step by step, such as a training plan or a goal
- **Statistics** — The app looks for what goes together in your data, such as sleep and mood, and helps you check it
<!-- /tools -->

Each tool can be set up: its fields, its units, its reminders, how it shows on the zone.

### What links them

A **variable** is a figure worked out from the entries, such as the day's calories or the week's kilometres. A Path compares it to a threshold, a Chart draws it, the AI reads it. A **readout** puts figures in a short sentence, at the head of a zone or of the home screen, such as “3 glasses left today”, coloured when something needs doing. An entry can also **point** to another one, a meal to the food's sheet, a harvest to its plant. An entry can also work out fields by itself, such as a meal's calories from its food or a person's age.

### What happens by itself

A **Task** is a series of steps the app runs itself, without an AI: call an **API** (a service on the web such as a weather forecast, or a recipe of your own GitHub repository run by GitHub Actions), add or change an entry, run a routine. It starts by hand, on a schedule, or when something happens: an entry written, a figure crossing a threshold, an **event** such as a reminder or a session ready.

### With an AI, if you want

An AI knows the same pieces you do. Ask it “set me up to train for a half marathon”, and it creates the zone, the tools and the links between them. It then reads the tools, adds entries to them, creates new ones and sets them up. Everything stays possible without AI.

- You talk to it in a conversation, attaching a tool or a zone in one gesture, over the period you care about.
- Before any change, you can require it to show what it is about to do and wait for your approval, for the whole app, a zone, a tool or a conversation.
- When it lacks some information, it asks you as a field to fill in.
- It can speak as an **identity**, with its own voice and character, created in the app or imported from a file, chosen for a routine or a conversation.
- A **routine** is a message for it, prepared once. It works on it on its own, on a schedule or when something happens: “every Sunday evening, sum up my week”. Or the routine opens a conversation you come back to: “let’s review my week”. It can create routines too.
- An AI running elsewhere, such as Claude, ChatGPT or a free model on your computer with LM Studio, can also plug into the app as a connector, and work on the tools from there.

You bring your own API key, from one of these providers:

<!-- providers -->
**Claude**, **OpenAI**, **DeepSeek**
<!-- /providers -->

or from any service that speaks OpenAI's API (Ollama, LM Studio, OpenRouter…). The app shows what each exchange costs.

### Your way

You lay out each zone's tiles as you like, choose each tool's icon and colour, and the look of the whole app:

<!-- themes -->
- **Cosy** — Like a phone in a gentle game: round and plump, everything bounces, its own sounds
- **Retro** — Pixel art: whole pixels, a drawn font, pixel icons, its own sounds
- **Cut paper** — Coloured sheets cut with scissors, laid askew on kraft paper, its own sounds
- **Ink and wash** — Like an ink wash painting: cream paper, black ink and a single seal red, plenty of empty space, its own sounds
- **Metro** — Like metro signage: each tool a line in its colour, each zone a station, its own sounds
- **Swiss** — Like a Swiss poster: a strict grid, black and white and a single red, the numbers large, its own sounds
- **Material** — Clear and sober, in the colour of your choice
- **Blueprint** — Like an architect's blueprint: fine lines on grid paper, dimensions and hatching, its own sounds
- **E-reader** — Like an e-reader: pure black and white, patterns instead of greys, nothing that moves
<!-- /themes -->

## Getting started

Download the latest version's APK from the [releases page](https://github.com/badibam/treelune/releases), or build the app from source (see below). It is not on F-Droid yet.

On first launch, you choose between a visit and an empty app. The visit takes place in a **demo**: twelve weeks in the life of Camille, who trains for a half marathon, works freelance, cooks, grows things on her balcony and learns Italian before a trip to Rome. You record a meal, lighten a training plan, look for what helps her sleep, and see how it was built. The **Guide** (the book at the top of the home screen) then shows, one page at a time, how to do what you want, such as recording something in a single touch, moving towards a goal or getting help from an AI. It also explains each tool.

## Your data

- Everything is stored on the phone. No account, no telemetry, no ads.
- Nothing goes to an AI unless you asked for it: when you write to it, or when a scheduled routine runs. What goes then is sent only to the chosen provider, with your key, which is stored encrypted on the phone.
- An API is called only at the address you declared, or in the GitHub repository you set, with what the Task gives it.
- To show what exchanges cost, the app downloads a public list of model prices (LiteLLM, on GitHub). It sends nothing.
- Once the connector is enabled, its exchanges go through an HTTPS relay whose address you give, or through Tailscale Funnel with your own Tailscale account.
- Everything is backed up and restored as one file, which the app copies after each change into a chosen folder. A sound or a video you link from a folder of the phone stays there: the backup keeps only the link.

## Project status

The app is in active development. It is used every day, but anything may still change, the shape of the data included. Keep backups.

<!-- status -->
- Version 0.9.18
- Android 8.0 or later
- A 64-bit phone (arm64)
- Languages: English, French
<!-- /status -->

## For developers

Kotlin, Jetpack Compose and Room. Everything that acts on the data — the interface, the AI, the scheduler — goes through one entry point, which gives the AI exactly the user's moves. A tool type is added without touching the app's core.

```bash
git clone https://github.com/badibam/treelune.git
cd treelune
./run            # the menu: build, install, test…
./run build      # the debug APK
```

The technical documentation starts at [`docs/reference.md`](docs/reference.md).

## Licence

[GPL-3.0-or-later](LICENSE), that is version 3 of the GNU General Public License, or any later version.
