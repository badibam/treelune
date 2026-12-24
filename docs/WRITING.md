# Writing for the user

Every text the user reads follows these rules: the app's texts (`shared`, tools, themes, Guide, notifications), the demo (`texts-*.json`), the READMEs, the release notes and the F-Droid listing, and the user's own setup: the texts written in their app (notes, descriptions, a Path's explanations) and the words of a setup session. The reader is discovering the app and does not know its code: nothing of the register of the internal docs and the commits.

## The sentence

- One sentence, one idea, with a real verb.
- The subject of a verb is whoever really does the action: the user (touch, note, choose) or a program that really runs ("a Task creates an entry", "a notification arrives"). Never a notion, a measure or a piece of the setup made to act ("the sap holds the pale green", "the practice counts the breaks"), nor a thing doing what the user does ("the message opens a conversation", rather "touch the bubble to start a conversation"). Verbs of saying are the usual slip: say what the reader sees and what they learn from it, "when the sap is green, the week is held", not "the colour says the gap". A passive that hides an abstraction is the same slip: « j'ai fait au moins 90 % de ce que j'attends », not « 90 % de l'attendu a été fait ». Test each sentence: who does that, really?
- Say what is measured, over what, and from which threshold, in a whole sentence. No elliptic formula that leaves the reader to guess ("A practice that starts"). « Premier niveau. Tu l'atteins quand, sur les 7 derniers jours, tu as fait au moins 90 % de ce que tu attends. »
- Titles, buttons and windows are sentences too, and follow the same rules: they are where the elliptic formula comes back. Not « Premiers pas : terminé » but « Tu as terminé les premiers pas » ; not « Continuer : Brancher une IA » but « Continuer la visite », the window saying in a sentence what comes next; not « Un repas » but « Note un repas de Camille ». A button or a title may be a verb and what it acts on, never two pieces joined by a colon. What is announced says what the reader will do or see, never a riddle meant to make them curious.
- No avalanche of you and your (in French tu, ton, ta, tes, or vous, votre, vos): an article is enough when it is clear who is meant ("a first zone", "the list"), and "one" or a passive turn lightens the sentence.
- The why before the how: what it is for, then where to touch. A button is named in a sentence that says why to touch it.
- A colon announces a list or an example, never half a sentence; no semicolon.
- A list of examples says that it is one (« comme », « par exemple », « ou autre chose », “such as”, “or anything else”): bare after a colon (« Des fiches : aliments, livres, plantes »), it reads as everything there is.
- An example is announced by its word, « Exemple : », “Example:”, as soon as it is one, a single case included: « De combien la note augmente à chaque cran du curseur. Exemple : si tu mets 0,5, tu pourras noter 3, puis 3,5, puis 4. »
- A setting's explanation says what the user does, then what the app does in return, in whole sentences, even if it is longer. Test it on someone who has never seen the app: do they know what it changes for them? Not « Une routine ne demande jamais » (what? to whom?) but « Quand une routine travaille toute seule, elle modifie les entrées sans te demander ton accord, même si cette case est cochée. »
- A word of the app (entry, zone, pointer, attempt) is explained where it first appears, then stays the same: "configuration", not "config".
- No precision against a misunderstanding the reader does not have yet.
- No repeated formula ("Then Next."): the button can be seen.
- Each language's quotation marks: « » in French, “ ” in English.

## The usual failing, and the model

- The failing is to sum up. Whoever writes knows how the app works, and leaves out what is obvious to them: what happens, to what, for whom. A short sentence is not a clear one. Replacing an elliptic formula by another, shorter or prettier, corrects nothing: start again from what the reader does not know.
- The plain verb, never the image: « les entrées sont envoyées à l'IA », not « les entrées partent » ; « l'app l'ajoute à la liste », not « elle rejoint la liste ».
- A name is looked for before an explanation: one that says the thing makes the « ? » useless (« Chiffres après la virgule », not « Nombre de décimales » with a help). A name may be long: « Demander mon accord avant de modifier les entrées ».
- A name taken from the code or from the trade is replaced by what the user does or sees: « Occurrence » → « Juste la date et l'heure » ; « Booléen » → « Oui ou non » ; « Pas » → « Écart entre deux notes » ; « Label minimum » → « Ce que veut dire la note la plus basse » ; « Résumé » on a Tracking's tile → « Dernière entrée ».
- One word per thing in every screen: « motif » (not texture), « réponse » for what a choice offers (not option), « tes champs » (not champs supplémentaires), « raccourci », « entrée », « demander mon accord » (not protéger, valider).
- The model is the configuration of a Tracking, corrected and approved by the author on 2026-12-24 (`tools/tracking/strings-fr.xml`, the `help_…` of `shared-fr.xml`): read it before writing another screen. A new screen is written from it and applied without being shown first: the author reads everything again at the end, in the app. When a text is refused, look for the same fault in all the others.

## Who we talk to

- In French, the user is addressed as tu everywhere: the app's texts (the `*-fr.xml`), the demo (`texts-fr.json`) and `README.fr.md`, which shows the presentation sentences of the tools and the themes among its own. `scripts/check_french_address.py` refuses vous, votre and vos in these texts at every `./run test`. English says you.
- In the user's own setup, a text about themselves speaks in their voice, je: « Je l'atteins quand, sur les 7 derniers jours pris en compte, j'ai fait au moins 90 % de ce que j'attends. »
- French is written first; English is its translation.
