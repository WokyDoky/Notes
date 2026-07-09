# QNotes

A lightweight, single-file, sticky-notes-style rich text editor built with Java Swing. No external dependencies


## Requirements

- JDK 8 or later (uses only standard library classes — `javax.swing.text.rtf.RTFEditorKit` and friends).

## Build & Run

```bash
javac NotesApp.java
java NotesApp
```

## Keyboard Shortcuts

| Shortcut | Action |
|---|---|
| `Ctrl+N` | New note |
| `Ctrl+W` | Close current note |
| `Ctrl+S` | Save As... (export current note to `.rtf`/`.txt`) |
| `Ctrl+B` | Toggle bold on selected text |
| `Ctrl+=` (or numpad `+`) | Increase font size |
| `Ctrl+-` (or numpad `-`) | Decrease font size |

All formatting shortcuts also work through the **Format** menu, and file actions through the **File** menu.

## Where your notes are stored

Notes autosave to a hidden folder in your home directory:

```
~/.qnotes/
├── manifest.txt      # tab titles, in order
├── note_0.rtf         # tab 0's content
├── note_1.rtf         # tab 1's content
└── ...
```

This folder is managed automatically — you shouldn't need to touch it directly. On launch, QNotes reads `manifest.txt` and restores every tab (title + formatting) exactly as it was left. Deleting the `~/.qnotes/` folder will reset the app to a single blank note the next time it starts.

If you want to keep a note somewhere else permanently (e.g. to share it or archive it), use *File → Save As...* rather than editing files in `~/.qnotes/` by hand.

## Customization

A few things are easy to tweak directly in `NotesApp.java`:

- `AUTOSAVE_INTERVAL_MS` — how often the background autosave runs (default: 5000ms).
- `DEFAULT_FONT_SIZE` — the starting font size for new/blank notes (default: 18pt).
- `APP_DIR_NAME` — the name of the hidden data folder (default: `.qnotes`).

## Notes on design

- There is exactly **one window** in this app — new notes open as additional tabs, not new windows. Closing the window (the title bar `X`) autosaves and quits the whole app; use *File → Close Note* (`Ctrl+W`) to close just the current note without exiting.
