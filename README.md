# My Study Buddy Golu

**Version 0.5.0.0** — Batch 5: Study Manager, Study Popups, Goals, Checklist, Focus and Progress come to Golu, with SP Launcher backup import.

Golu is a study buddy powered by Google Gemini: chat with him, talk
to him by voice or live, turn your PDFs into quizzes, notes,
flashcards and one-liners, read them back in the reader, and let him
build you learning web apps.

This release installs **over** the previous Golu Study Buddy app
(same package `com.spdev.mypetgolu`, same signing), so your chats,
library, files, skills, memory and API keys are kept.

## What changed in 0.5.0.0

- **Study Manager** (Home > Study): Course > Subject > Topic >
  Class tree - add, rename, delete (with everything inside),
  reorder, tap a class to complete it, deadline + reminder on
  topics and classes, Completed/Pending/Missed counts and a
  "Due soon (7 days)" card.
- **Study Popups** (Home > Study): flashcard decks from card-file
  import (JSON, MCQ options flattened), add by hand, search,
  per-deck on/off, practice mode (Again / Got it), and popup
  notifications inside your chosen hours (Show -> answer ->
  True/False; wrong cards return after 1/3/5/7 days). Popups are
  notifications, not screen overlays - no draw-over-apps
  permission, same as SP Launcher.
- **Goals** (Home > My Progress): LIMITED goals fill from a start
  label to an end label toward a target, UNLIMITED goals just
  count; tick button on each card, optional daily reset.
- **Checklist** (Home > My Progress): tasks with priority, due
  date, reminder (Done / Snooze 10m / Snooze 1h), daily/weekly
  repeat, reorder, and up to 3 "Today" picks.
- **Focus** (Home > Study): presets (Quick 15 / Pomodoro 25 /
  Deep 45 / Long 60, editable), start from a preset, a pending
  Study Manager class, or a new study task. Unlike the launcher,
  the active session is **saved** - closing or killing the app
  does not lose it; the end alarm records it, pause/resume works,
  stopping early records the minutes so far, and minutes are
  added to the linked class + topic (`studiedMinutes` is now
  persisted properly - the launcher never saved it).
- **Progress** (Home > My Progress): 7-day window (-3..+3 days)
  with done/total bars for Study Tasks, Reminders, Checklist,
  Study Popups and Focus (+minutes), Focus minutes by subject,
  and the Golu Stats summary on the same screen.
- **Import from SP Launcher** (Settings > Backup & Restore):
  pick an SP Launcher backup (ZIP or old plain JSON) and Golu
  **merges** Study Manager, Study Popups (+settings), Goals,
  Checklist (+today's picks) and Focus presets/sessions -
  duplicates are skipped, nothing is deleted, and PINs,
  wallpapers, apps and API keys are never imported. Goals and
  Checklist will exist in **both** apps with separate data:
  import brings a copy, there is no live sync. SP Launcher
  itself is untouched by this release.
- Everything above is included in Golu backup/restore (old
  backups still restore; backup format version unchanged).
- Installs over 0.4.2.0 (same package and signing); all data kept.

## What changed in 0.4.2.0

- **PDF Reader voice reads words, not alphabets**: Android writes
  Golu PDFs one glyph at a time; the text extractor now tracks
  glyph positions, so same-line letters join into words and only
  real line breaks break lines. Letter-spaced words, ligatures and
  line-break hyphenation are normalised, and markdown symbols are
  never read aloud.
- **Text Viewer voice no longer skips words**: mixed Hindi+English
  text is spoken in script-wise segments, each with its own voice
  language (one language for a whole mixed chunk made the voice
  skip the other script), speech-clean text is not cleaned twice,
  and the speaking watchdog no longer cuts chunks mid-sentence.
- **Memory > Suggest from chats** shows a progress dialog at once,
  cannot be double-started, and every failure is a clear dialog -
  no silent crash, no stuck button.
- **Per-task AI models, complete**: every AI job now has its own
  model + API key selector in Settings > AI models (per task) -
  Chats, Talk, Live, Memory Builder, Library Manager, Files
  Manager, **Time Table Maker**, **Web App Feedback** and
  **Live Delegate Helper**. Default for every task is
  `gemini-3.5-flash-lite` (Live keeps its Live model) until you
  change it; picks persist and are included in backup.
- **Text button beside PDF**: Notes / One Liners / quizzes /
  flashcards / questions opened from Chat or Library (Reader) now
  have **Text...** next to **PDF...**, with the same actions -
  Open in Text Viewer, Download, Share, Save to Files Folder,
  Choose location - exporting a plain `.txt`. Library long-press
  also gained **Export as Text...**.
- **Time Table AI fixed**: Improve with AI uses the Time Table
  Maker model/key, shows progress with the model name, and every
  failure is a dialog naming the model - no silent crash.
- **Chat powers rule**: the AI gets no unnecessary powers in
  Chats. Data the student attaches/shares (e.g. a Time Table) is
  read-only context it may discuss; it cannot create or edit a
  Time Table or other app data from chat - applying a plan stays
  on the Time Table screen, by the student's hand.
- Installs over 0.4.1.0 (same package and signing); all data kept.

## What changed in 0.4.1.0

- **Auto-backup folder check after restore**: a backup only carries
  the auto-backup folder as a name/address - the folder permission
  itself does not transfer to a new phone or reinstall. Right after
  a restore, Golu now checks immediately (no waiting for the 3-day
  reminder): if the restored folder is missing, does not match this
  device, or is not accessible here, a clear notification says so
  and tapping it opens Settings straight at the folder picker to
  pick the folder again. If the folder is fine on this device, no
  notification is shown and any old setup reminder is cleared.
- Installs over 0.4.0.0 (same package and signing); all data kept.

## What changed in 0.4.0.0

- **Time Table** (Home > My Progress): create, edit and delete study
  time tables with day/time/subject/task entries, **Improve with AI**
  (preview first, replaces entries only after you confirm), tick
  entries/tasks complete, and see productivity - completion %,
  today, last 7 days and completion streak. Attach a time table in
  any Chat from the + button (or the ⋮ menu) and ask Golu about it.
  Tables are saved on the device and included in backup/restore.
- **Doubts Section**: doubts are no longer asked directly. Save them
  from quiz questions, flashcards (reader + player), one-liners,
  questions, notes, or any chat message (long-press > Save doubt),
  or add one by hand. The Doubts screen (Home, Chat ⋮ menu, Reader)
  lists topic, source and date; ask anytime in the Tutor chat with
  the saved context, mark Resolved/Reopen, or delete. Open/All/
  Resolved filters included; doubts are in backup/restore.
- **Voice for PDF & Text Viewer**: Play / Pause / Stop read-aloud in
  the PDF Reader (page by page, stops when you change page or leave)
  and the Text Viewer. Markup is never read aloud and maths is
  spoken in words. PDFs need a text layer - PDFs Golu generates and
  most typed PDFs work; scanned-image PDFs show a friendly
  "no text layer" message. Pause resumes from the current sentence.
- **Voice mode loads the voice engine**: turning on Talk or Chat
  "Voice reply" (and opening the PDF/Text readers) warms up TTS so
  the first spoken words are not delayed. A phone without a TTS
  engine is handled gracefully.
- **Memory values edit**: tap any memory (Home > Memory) or its
  Edit button to change its value and save; Delete is there too.
  Edits are deduped, persisted and included in backup.
- **Logo settings on Home only**: the duplicate Jarvis Logo section
  was removed from Settings (like Day/Night/System before it).
- **Auto-backup folder setup reminder**: if the auto-backup folder
  is not set up or access was lost, one clear notification (at most
  once every 3 days, never spammy) reminds you; tapping it opens
  Settings straight at the folder picker.
- Installs over 0.3.0.0 (same package and signing); all data kept.
  Backups from older versions still restore.

## What changed in 0.3.0.0

- **PDF Reader fixed**: pages were blank in 0.2.0.0 because the
  reader rendered into an RGB_565 bitmap, which Android's
  PdfRenderer rejects ("Unsupported pixel format"). It now renders
  ARGB_8888 (still one page at a time, capped for low-RAM phones),
  and any open/render error shows the real reason in large,
  readable text instead of a small toast.
- **Rich text chat + PDF**: Golu can now write with headings,
  bullet/numbered lists, quotes, code, **bold**, *italic*,
  strikethrough, highlight, colours (`[color=red]...[/color]`),
  bigger/smaller text (`[big]`, `[small]`) and maths
  (`$x^2$`, `$\frac{1}{2}$`, `$\sqrt{9}$`, `$\pi r^2$`, `H_2O`).
  The same formatting appears in chat bubbles, the Reader, and
  exported PDFs (notes, Library, Chat/Talk/Live transcripts).
  Voice replies never read the markers aloud - maths is spoken in
  words ("x squared", "1 by 2", "square root of 9", "pi").
  Your own messages stay plain, exactly as typed.
- **New skills: Story Writer and Book Writer** - complete stories
  and structured mini-books/chapters, saved to the Library and
  exportable as organised PDFs. Existing installs get them
  automatically; your own skills are never overwritten.
- **Home sections, Super Students Friendly**: Study, My Progress,
  Look & Logo and More, with clear labels ("Chats - Ask doubts",
  "Revision - Revise weak topics", ...). Friendlier empty states.
- **Day/Night/System: ONE control, on Home only.** The duplicate
  Night mode and logo Day/Night options were removed from
  Settings; the logo follows the Home control. The choice is
  saved and survives app restart.
- **More logo styles**: Hex Core, Spiral Galaxy, Concentric
  Rings, Sun Rays and Diamond Star join the original five (ten in
  total), pickable from Home > Look & Logo, or by asking in chat
  (Settings copy removed in 0.4.0.0).
- **Upload attach is optional**: uploading from Chat clearly says
  attaching is optional - "Save only - don't attach" keeps the
  file in the Files Folder without attaching it. The folder
  picker can create a new folder, or a sub-folder inside any
  existing folder or the folder you just created, without leaving
  the picker (Chat upload, Files upload, Save to Files Folder).
- **Text/JSON open directly**: tap a text or JSON file in Files,
  in the attach picker, or on the chat attachment chip and it
  opens straight away in the new in-app Text Viewer (JSON
  pretty-printed), like PDFs open in the PDF Reader. Long-press
  in Files still gives Download / Share / Save a copy / Delete.
- Backup format is unchanged; this version installs over 0.2.0.0
  with all data kept.

## What changed in 0.2.0.0

- **Upload from Chat**: the + button (and the new ⋮ header menu) can
  upload a local file straight into the in-app Files Folder — pick the
  folder, pick the file, and attach it to the chat right away if you
  like. It then shows in Files and attaches like any other file.
- **PDFs everywhere**: any PDF the app makes or shows — a note PDF
  from the Reader or Library, a Library/Files/Skills/Memory PDF
  export, a Chat/Talk/Live transcript PDF — can be opened in the new
  in-app **PDF Reader**, downloaded to the device Downloads folder,
  shared, saved into the Files Folder, or saved to a location you
  choose. The PDF Reader has Prev/Next with "Page x of y", zoom
  buttons and pinch-to-zoom, renders one page at a time (light on
  low-RAM phones), and its Actions button offers the same
  download/share/save choices for the PDF you are reading.
- **Other files too**: tap any file in Files for Open (PDF in the PDF
  Reader, text/JSON in a viewer, images in another app), Download,
  Share, Save a copy and Delete. JSON/PDF/ZIP exports from Library,
  Files, Skills and Memory now ask where the file should go:
  Downloads, Share, Files Folder, or a location you choose.
- **Chat, Talk and Live export**: export the conversation text as a
  plain, organised PDF or a text file (title, date, "You"/"Golu"
  speaker labels), then download, share or save it. Entry points:
  Chat ⋮ menu, Talk Export button, Live Export button.
- Files saved into the Files Folder are included in the full backup,
  as before. Backup format is unchanged; this version installs over
  0.1.0.0 with all data kept.

## What changed in 0.1.0.0

- **Removed: the Play section** (offline voice quiz). Quizzes in
  Chats/Library, the Reader quiz, Flashcards, Revision (SRS) and
  Doubts all stay.
- **Removed: scheduled messages** (the Schedules screen, schedule
  notifications and direct notification reply). Reminders stay —
  ask in Chats, Talk or Live, or use Home > Reminders.
- **Settings opens faster**: the screen is built once instead of
  twice, and the auto-backup folder status is checked in the
  background instead of blocking the screen.
- **Chats list cards wear their own colours**: each chat card now
  matches that chat's theme colour, and opening a chat no longer
  recolours the whole list.
- **Logo below the header** inside a chat, like a messaging app;
  other screens keep the logo strip at the top.
- Home navigation regrouped; update checks now point at this
  repository's releases.
- Backup format is unchanged (v1): backups from older versions
  still restore; keys belonging to removed features are ignored.

## What is inside

- **Home** — the Jarvis logo on top, then study-first sections:
  Study (Chats, Talk, Live, Library, Files, Skills), My Progress
  (Revision, Stats, Doubts, Time Table, Memory, Reminders,
  Flashcards),
  Look & Logo (the single Day/Night/System control, logo style /
  colour / animation / on-off) and More (Themes, Settings).
- **Chats (AI agent)** — multiple chats with Gemini, each with its
  own model, API key, skills and preset colour wallpaper (palette
  button in the header). Attach up to 10 files at once. Record
  voice notes; turn "Voice reply" on and answers arrive as voice
  notes. Long-press a message to copy, edit, regenerate, save to
  the Library or delete.
- **Talk** — voice-to-voice only, shown as voice-note widgets.
- **Live** — realtime voice over the Gemini Live API, with
  barge-in, a volume slider and tools (edit logo, change safe app
  settings, set reminders, delegate bigger study work).
- **Themes** — preset colour wallpapers as the global theme and
  per-screen wallpapers for Talk, Live and new chats.
- **Library / Files / Reader / PDF Reader / Text Viewer** —
  AI-created study material and your own PDFs, in folders, with
  search; tap an item to read or play it one question/card at a
  time. Export / Import as JSON, PDF or ZIP, with a choice of
  destination (Downloads, Share, Files Folder, or a chosen
  location). PDFs open in the built-in PDF Reader with page
  navigation and zoom; text/JSON open directly in the Text Viewer.
- **Skills** — built in: Golu Tutor, Quiz Maker, Flashcard Maker,
  One Liner Maker, Questions Asker, Web App Maker, Notes Maker,
  Story Writer, Book Writer, plus your own custom prompts.
- **Memory, Revision, Stats, Doubts, Time Table, Flashcards,
  Reminders** — remembered facts, spaced revision from wrong
  answers, streak and accuracy, saved doubts (ask anytime), study
  time tables with completion tracking, flashcards player, exact
  reminders.
- **Backup & Restore, Auto Backup, System Alerts** — one ZIP with
  everything (keep it private: it includes your API key), daily
  backup to a folder you pick, daily GitHub update check.

## Data & privacy

- Three on-device databases: `golu_user.db`, `golu_ai.db`,
  `golu_app.db`.
- Only your messages and attached files go to Gemini in Chats;
  voice streams to Gemini Live only during a Live session. The
  API key stays on the device.

## Tech notes

- Native Android, Java, no AndroidX, no third-party dependencies:
  platform APIs + `org.json` + `HttpURLConnection` only. All UI is
  built in code. Portrait only, light on low-RAM phones.

## Build the APK

Every push to `main` runs GitHub Actions, builds the APK and
publishes it to the versioned release (for example `v0.5.0.0`):

```
https://github.com/sp-dev-22/My-Study-Buddy-Golu/releases/download/v0.5.0.0/Golu.apk
```

Local build: `gradle assembleDebug`
(`app/build/outputs/apk/debug/app-debug.apk`).

Permissions: internet (Gemini), microphone (Talk/Live/voice
notes), vibration, notifications, exact alarms and boot
(reminders, auto backup, update checks).

## License

PolyForm Noncommercial License 1.0.0 — see [LICENSE](LICENSE).
Copyright 2026 Somdatt Prajapat. Noncommercial use only.
