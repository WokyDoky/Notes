import javax.swing.*;
import javax.swing.text.*;
import javax.swing.text.rtf.RTFEditorKit;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

/**
 * NotesApp
 * ---------------------------------------------------------------------------
 * A lightweight, single-file, sticky-notes-style rich text editor.
 *
 * Features:
 *   - Multiple notes are managed as tabs in a JTabbedPane.
 *   - Each tab hosts a JTextPane (wrapped in a JScrollPane) configured with
 *     the standard RTFEditorKit so it natively supports rich text (bold,
 *     font size, etc.) and can be read/written as .rtf without any external
 *     libraries.
 *   - A background javax.swing.Timer autosaves every open note to a hidden
 *     folder in the user's home directory every few seconds, and again on
 *     window close, so the user never has to manually hit "Save".
 *   - On startup, the hidden folder is scanned and all previously open notes
 *     (with their titles and formatting) are restored automatically.
 *   - A "Save As..." option under the File menu lets the user manually export
 *     the currently active note to an .rtf or .txt file of their choosing.
 *
 * Everything lives in this one file and only uses javax.swing.*, java.awt.*,
 * and java.io.* - no external dependencies required.
 * ---------------------------------------------------------------------------
 */
public class NotesApp extends JFrame {

    // -------------------------------------------------------------------
    // Persistence configuration
    // -------------------------------------------------------------------

    /** Hidden folder (inside the user's home directory) where notes live. */
    private static final String APP_DIR_NAME = ".qnotes";

    /** Name of the manifest file that records tab titles and their order. */
    private static final String MANIFEST_FILE = "manifest.txt";

    /** How often (in milliseconds) the autosave timer fires. */
    private static final int AUTOSAVE_INTERVAL_MS = 5000; // every 5 seconds

    /** Starting font size (in points) for new/blank notes. Tweak as desired. */
    private static final int DEFAULT_FONT_SIZE = 24;

    /** The actual folder on disk, e.g. ~/.qnotes/ */
    private final File dataDir;

    // -------------------------------------------------------------------
    // UI components
    // -------------------------------------------------------------------

    private final JTabbedPane tabbedPane;

    // Format menu actions are declared as fields so both the menu items and
    // the Ctrl+B keyboard shortcut can share the exact same Action instance.
    private final Action boldAction = new ToggleBoldAction();
    private final Action increaseFontAction = new ChangeFontSizeAction(2, "Increase Font Size");
    private final Action decreaseFontAction = new ChangeFontSizeAction(-2, "Decrease Font Size");

    // Simple counter used only to generate a friendly default title for new,
    // never-before-saved notes (e.g. "Note 3").
    private int newNoteCounter = 0;

    public NotesApp() {
        super("QNotes - Lightweight Notes");

        // Resolve/create the hidden data directory: ~/.qnotes/
        dataDir = new File(System.getProperty("user.home"), APP_DIR_NAME);
        if (!dataDir.exists()) {
            dataDir.mkdirs();
        }

        setSize(800, 600);
        setLocationRelativeTo(null);

        // We handle the close event ourselves so we can autosave first,
        // rather than letting Swing tear the window down immediately.
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);

        tabbedPane = new JTabbedPane();
        getContentPane().add(tabbedPane, BorderLayout.CENTER);

        buildMenuBar();

        // Try to restore previously saved notes; if none exist, start fresh
        // with a single blank note so the user always has somewhere to type.
        loadNotesFromDisk();
        if (tabbedPane.getTabCount() == 0) {
            addNewTab(nextDefaultTitle(), null);
        }

        // Final-autosave-on-close: guarantee nothing typed is ever lost.
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                autosaveAll();
                dispose();
                System.exit(0);
            }
        });

        // Background autosave timer - fires repeatedly for the life of the app.
        Timer autosaveTimer = new Timer(AUTOSAVE_INTERVAL_MS, e -> autosaveAll());
        autosaveTimer.setRepeats(true);
        autosaveTimer.start();

        setVisible(true);
    }

    // =====================================================================
    // Menu bar construction
    // =====================================================================

    private void buildMenuBar() {
        JMenuBar menuBar = new JMenuBar();

        // ---------------- File menu ----------------
        JMenu fileMenu = new JMenu("File");

        JMenuItem newNoteItem = new JMenuItem("New Note");
        newNoteItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK));
        newNoteItem.addActionListener(e -> addNewTab(nextDefaultTitle(), null));

        JMenuItem closeNoteItem = new JMenuItem("Close Note");
        closeNoteItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK));
        closeNoteItem.addActionListener(e -> closeCurrentTab());

        JMenuItem saveAsItem = new JMenuItem("Save As...");
        saveAsItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK));
        saveAsItem.addActionListener(e -> saveCurrentTabAs());

        JMenuItem exitItem = new JMenuItem("Exit");
        exitItem.addActionListener(e -> {
            autosaveAll();
            dispose();
            System.exit(0);
        });

        fileMenu.add(newNoteItem);
        fileMenu.add(closeNoteItem);
        fileMenu.addSeparator();
        fileMenu.add(saveAsItem);
        fileMenu.addSeparator();
        fileMenu.add(exitItem);

        // ---------------- Format menu ----------------
        JMenu formatMenu = new JMenu("Format");

        JMenuItem boldItem = new JMenuItem(boldAction);
        boldItem.setText("Toggle Bold");
        boldItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK));

        JMenuItem increaseItem = new JMenuItem(increaseFontAction);
        // "Ctrl +" - bound to VK_EQUALS since '+' sits on the unshifted '='
        // key on most layouts; the numpad '+' is bound separately below.
        increaseItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK));

        JMenuItem decreaseItem = new JMenuItem(decreaseFontAction);
        decreaseItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK));

        formatMenu.add(boldItem);
        formatMenu.addSeparator();
        formatMenu.add(increaseItem);
        formatMenu.add(decreaseItem);

        menuBar.add(fileMenu);
        menuBar.add(formatMenu);
        setJMenuBar(menuBar);
    }

    private String nextDefaultTitle() {
        newNoteCounter++;
        return "Note " + newNoteCounter;
    }

    // =====================================================================
    // Tab management helpers
    // =====================================================================

    /**
     * Creates a new tab containing a rich-text JTextPane.
     *
     * @param title       the title to show on the tab
     * @param sourceFile  an existing .rtf file to load content from, or null
     *                    for a blank note.
     */
    private void addNewTab(String title, File sourceFile) {
        JTextPane textPane = new JTextPane();

        // Using "text/rtf" as the content type automatically installs an
        // RTFEditorKit (a standard part of javax.swing.text.rtf) and gives us
        // a document that natively understands bold, font size, etc., and
        // that we can read/write straight to/from .rtf files.
        textPane.setContentType("text/rtf");

        // Bump the pane's base style up from Swing's small ~12pt default.
        // Any explicit sizes already saved in a loaded .rtf note (e.g. from
        // the Increase/Decrease Font Size actions) still take precedence,
        // since character-level attributes always override the base style.
        StyledDocument styledDoc = textPane.getStyledDocument();
        Style defaultStyle = styledDoc.getStyle(StyleContext.DEFAULT_STYLE);
        StyleConstants.setFontSize(defaultStyle, DEFAULT_FONT_SIZE);
        SimpleAttributeSet startingAttrs = new SimpleAttributeSet();
        StyleConstants.setFontSize(startingAttrs, DEFAULT_FONT_SIZE);
        textPane.setCharacterAttributes(startingAttrs, false);

        if (sourceFile != null && sourceFile.exists()) {
            try (FileInputStream fis = new FileInputStream(sourceFile)) {
                RTFEditorKit kit = (RTFEditorKit) textPane.getEditorKit();
                kit.read(fis, textPane.getDocument(), 0);
            } catch (IOException | BadLocationException ex) {
                // If a saved note is somehow corrupted, don't crash the app -
                // just start that tab blank and log the problem.
                ex.printStackTrace();
            }
        }

        // Bind Ctrl+B directly to the text pane too, so the shortcut works
        // even if focus handling of the menu accelerator ever misbehaves.
        textPane.getInputMap().put(KeyStroke.getKeyStroke("control B"), "toggle-bold");
        textPane.getActionMap().put("toggle-bold", boldAction);

        // Font size shortcuts: Ctrl+= / Ctrl+- (the common "zoom in/out"
        // convention), plus the numpad Ctrl+Add / Ctrl+Subtract variants.
        textPane.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK), "increase-font");
        textPane.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ADD, InputEvent.CTRL_DOWN_MASK), "increase-font");
        textPane.getActionMap().put("increase-font", increaseFontAction);

        textPane.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK), "decrease-font");
        textPane.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, InputEvent.CTRL_DOWN_MASK), "decrease-font");
        textPane.getActionMap().put("decrease-font", decreaseFontAction);

        JScrollPane scrollPane = new JScrollPane(textPane);
        tabbedPane.addTab(title, scrollPane);
        tabbedPane.setSelectedComponent(scrollPane);
    }

    /** Closes whichever tab is currently selected (if any remain). */
    private void closeCurrentTab() {
        int index = tabbedPane.getSelectedIndex();
        if (index != -1) {
            tabbedPane.remove(index);
            // Immediately persist so the removed note's file is cleaned up
            // on the very next autosave pass rather than lingering on disk.
            autosaveAll();
        }
    }

    /** Returns the JTextPane hosted in the tab at the given index, or null. */
    private JTextPane getTextPaneAt(int index) {
        Component comp = tabbedPane.getComponentAt(index);
        if (comp instanceof JScrollPane) {
            Component view = ((JScrollPane) comp).getViewport().getView();
            if (view instanceof JTextPane) {
                return (JTextPane) view;
            }
        }
        return null;
    }

    /** Returns the JTextPane of the currently selected tab, or null if none. */
    private JTextPane getCurrentTextPane() {
        int index = tabbedPane.getSelectedIndex();
        return index == -1 ? null : getTextPaneAt(index);
    }

    // =====================================================================
    // Autosave / restore (the "hidden folder" mechanic)
    // =====================================================================

    /**
     * Silently writes every open tab's content to ~/.qnotes/note_<i>.rtf and
     * records the tab titles/order in ~/.qnotes/manifest.txt. Also removes
     * any stale note_*.rtf files left over from tabs that no longer exist.
     */
    private void autosaveAll() {
        try {
            if (!dataDir.exists()) {
                dataDir.mkdirs();
            }

            int count = tabbedPane.getTabCount();
            StringBuilder manifest = new StringBuilder();

            for (int i = 0; i < count; i++) {
                manifest.append(tabbedPane.getTitleAt(i)).append('\n');

                JTextPane pane = getTextPaneAt(i);
                if (pane == null) continue;

                File noteFile = new File(dataDir, "note_" + i + ".rtf");
                try (FileOutputStream fos = new FileOutputStream(noteFile)) {
                    RTFEditorKit kit = (RTFEditorKit) pane.getEditorKit();
                    Document doc = pane.getDocument();
                    kit.write(fos, doc, 0, doc.getLength());
                }
            }

            // Persist the manifest (tab titles, in order) alongside the notes.
            File manifestFile = new File(dataDir, MANIFEST_FILE);
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(manifestFile))) {
                writer.write(manifest.toString());
            }

            // Clean up any note_N.rtf files whose index is no longer in use
            // (this happens after the user closes a tab).
            File[] existingNoteFiles = dataDir.listFiles((dir, name) -> name.matches("note_\\d+\\.rtf"));
            if (existingNoteFiles != null) {
                for (File f : existingNoteFiles) {
                    String digits = f.getName().replaceAll("[^0-9]", "");
                    int idx = Integer.parseInt(digits);
                    if (idx >= count) {
                        f.delete();
                    }
                }
            }
        } catch (IOException | BadLocationException ex) {
            // Autosave failures should never crash the app; just log them.
            ex.printStackTrace();
        }
    }

    /**
     * Reads the manifest + note_*.rtf files from the hidden folder (if any)
     * and rebuilds the tabs exactly as they were left, formatting included.
     */
    private void loadNotesFromDisk() {
        File manifestFile = new File(dataDir, MANIFEST_FILE);
        if (!manifestFile.exists()) {
            return; // first run - nothing to restore yet
        }

        List<String> titles = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(manifestFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                titles.add(line);
            }
        } catch (IOException ex) {
            ex.printStackTrace();
            return;
        }

        for (int i = 0; i < titles.size(); i++) {
            File noteFile = new File(dataDir, "note_" + i + ".rtf");
            addNewTab(titles.get(i), noteFile.exists() ? noteFile : null);
        }

        // Keep the "Note N" auto-naming counter from colliding with restored
        // titles like "Note 2" by scanning for the highest numeric suffix.
        for (String title : titles) {
            if (title.matches("Note \\d+")) {
                int n = Integer.parseInt(title.substring(5));
                newNoteCounter = Math.max(newNoteCounter, n);
            }
        }
    }

    // =====================================================================
    // Manual export ("Save As...")
    // =====================================================================

    private void saveCurrentTabAs() {
        JTextPane pane = getCurrentTextPane();
        if (pane == null) {
            JOptionPane.showMessageDialog(this, "There is no note to save.",
                    "Nothing to save", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export note as...");
        FileNameExtensionFilter rtfFilter = new FileNameExtensionFilter("Rich Text Format (*.rtf)", "rtf");
        FileNameExtensionFilter txtFilter = new FileNameExtensionFilter("Plain Text (*.txt)", "txt");
        chooser.addChoosableFileFilter(rtfFilter);
        chooser.addChoosableFileFilter(txtFilter);
        chooser.setFileFilter(rtfFilter);

        int result = chooser.showSaveDialog(this);
        if (result != JFileChooser.APPROVE_OPTION) {
            return; // user cancelled
        }

        File chosen = chooser.getSelectedFile();
        FileNameExtensionFilter activeFilter = (FileNameExtensionFilter) chooser.getFileFilter();
        String ext = activeFilter.getExtensions()[0]; // "rtf" or "txt"

        // Make sure the chosen file actually ends with the expected extension.
        if (!chosen.getName().toLowerCase().endsWith("." + ext)) {
            chosen = new File(chosen.getParentFile(), chosen.getName() + "." + ext);
        }

        try {
            if (ext.equals("rtf")) {
                try (FileOutputStream fos = new FileOutputStream(chosen)) {
                    RTFEditorKit kit = (RTFEditorKit) pane.getEditorKit();
                    Document doc = pane.getDocument();
                    kit.write(fos, doc, 0, doc.getLength());
                }
            } else {
                try (Writer writer = new OutputStreamWriter(new FileOutputStream(chosen))) {
                    writer.write(pane.getText());
                }
            }
            JOptionPane.showMessageDialog(this, "Saved to:\n" + chosen.getAbsolutePath(),
                    "Export complete", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException | BadLocationException ex) {
            JOptionPane.showMessageDialog(this, "Could not save file:\n" + ex.getMessage(),
                    "Save failed", JOptionPane.ERROR_MESSAGE);
        }
    }

    // =====================================================================
    // Format menu actions
    // =====================================================================

    /**
     * Toggles bold formatting on the current selection. Delegates to the
     * standard library's StyledEditorKit.BoldAction, which already knows how
     * to correctly flip bold on/off for a StyledDocument selection.
     */
    private class ToggleBoldAction extends AbstractAction {
        ToggleBoldAction() {
            super("Toggle Bold");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            JTextPane pane = getCurrentTextPane();
            if (pane == null) return;

            // Re-dispatch to the built-in bold action, targeting our pane
            // explicitly via the event source (works even without focus).
            Action delegate = new StyledEditorKit.BoldAction();
            delegate.actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, "bold"));
        }
    }

    /**
     * Increases or decreases the font size of the current selection by a
     * fixed delta. If there is no selection, the change is applied to the
     * "input attributes" instead, so subsequently typed text uses the new
     * size (mirrors how most rich text editors behave with no selection).
     */
    private class ChangeFontSizeAction extends AbstractAction {
        private final int delta;

        ChangeFontSizeAction(int delta, String name) {
            super(name);
            this.delta = delta;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            JTextPane pane = getCurrentTextPane();
            if (pane == null) return;

            StyledDocument doc = pane.getStyledDocument();
            int start = pane.getSelectionStart();
            int end = pane.getSelectionEnd();

            if (start == end) {
                // Nothing selected: adjust the size that will apply to newly
                // typed characters from here on.
                MutableAttributeSet inputAttrs = pane.getInputAttributes();
                int currentSize = StyleConstants.getFontSize(inputAttrs);
                if (currentSize <= 0) currentSize = 12; // sane fallback default
                int newSize = Math.max(4, currentSize + delta);

                SimpleAttributeSet newAttrs = new SimpleAttributeSet();
                StyleConstants.setFontSize(newAttrs, newSize);
                pane.setCharacterAttributes(newAttrs, false);
                return;
            }

            // Base the size change off of the first character in the
            // selection, then apply the new size across the whole selection.
            AttributeSet firstCharAttrs = doc.getCharacterElement(start).getAttributes();
            int currentSize = StyleConstants.getFontSize(firstCharAttrs);
            if (currentSize <= 0) currentSize = 12;
            int newSize = Math.max(4, currentSize + delta);

            SimpleAttributeSet newAttrs = new SimpleAttributeSet();
            StyleConstants.setFontSize(newAttrs, newSize);
            doc.setCharacterAttributes(start, end - start, newAttrs, false);
        }
    }

    // =====================================================================
    // Entry point
    // =====================================================================

    public static void main(String[] args) {
        // Build and show the UI on the Swing event-dispatch thread.
        SwingUtilities.invokeLater(NotesApp::new);
    }
}
