package dev.roman.gitsshaccounts;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An OpenSSH client config (ssh_config(5)) kept line by line, so that an unedited file is written back
 * byte for byte and an edit touches only the lines it changes: comments, order, spacing, quoting, line
 * endings and a BOM all survive. Only {@code Host} blocks with one concrete pattern are editable
 * ({@link SshAlias}); {@code Match} blocks, wildcard blocks and {@code Include} are read and left alone.
 */
final class SshConfigFile {
    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    // keyword, then whitespace or one '=' with optional whitespace around it (ssh_config(5)).
    private static final Pattern ENTRY = Pattern.compile("^(\\s*)([A-Za-z][A-Za-z0-9]*)(\\s*=\\s*|\\s+|$)(.*)$");
    private static final String DEFAULT_INDENT = "  ";

    /** One physical line: its text and the terminator that followed it ("" for a last line without one). */
    record Line(String text, String eol) {}

    /** A parsed {@code keyword value} line; {@code trailing} holds trailing whitespace and comment. */
    record Entry(String indent, String keyword, String separator, String value, String trailing) {
        String render() { return indent + keyword + separator + value + trailing; }
        Entry withValue(String newValue) {
            String sep = separator.isEmpty() ? " " : separator;
            return new Entry(indent, keyword, sep, newValue, trailing);
        }
    }

    /** A {@code Host} or {@code Match} block: its leading comments, header line and body. */
    record Block(int commentStart, int header, int end, String keyword, List<String> patterns) {
        boolean isHost() { return keyword.equalsIgnoreCase("host"); }
        boolean isAlias() { return isHost() && patterns.size() == 1 && isConcrete(patterns.get(0)); }
    }

    private final boolean bom;
    private final String eol;
    private final List<Line> lines;

    private SshConfigFile(boolean bom, String eol, List<Line> lines) {
        this.bom = bom;
        this.eol = eol;
        this.lines = lines;
    }

    /** Decodes strictly as UTF-8; a file that isn't valid UTF-8 is refused rather than re-encoded. */
    static SshConfigFile parse(byte[] bytes) throws CharacterCodingException {
        boolean bom = bytes.length >= 3 && Arrays.equals(Arrays.copyOf(bytes, 3), BOM);
        int offset = bom ? 3 : 0;
        String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset))
                .toString();
        List<Line> lines = new ArrayList<>();
        int crlf = 0, lf = 0, start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) != '\n') continue;
            boolean cr = i > start && text.charAt(i - 1) == '\r';
            if (cr) crlf++; else lf++;
            lines.add(new Line(text.substring(start, cr ? i - 1 : i), cr ? "\r\n" : "\n"));
            start = i + 1;
        }
        if (start < text.length()) lines.add(new Line(text.substring(start), ""));
        String eol = crlf > lf ? "\r\n" : lf > 0 ? "\n" : System.lineSeparator();
        return new SshConfigFile(bom, eol, lines);
    }

    static SshConfigFile empty() {
        return new SshConfigFile(false, System.lineSeparator(), new ArrayList<>());
    }

    byte[] toBytes() {
        StringBuilder sb = new StringBuilder();
        for (Line line : lines) sb.append(line.text()).append(line.eol());
        byte[] body = sb.toString().getBytes(StandardCharsets.UTF_8);
        if (!bom) return body;
        byte[] out = Arrays.copyOf(BOM, BOM.length + body.length);
        System.arraycopy(body, 0, out, BOM.length, body.length);
        return out;
    }

    // ---- reading ---------------------------------------------------------------------------------

    static Entry entry(String text) {
        String trimmed = text.strip();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return null;
        Matcher m = ENTRY.matcher(text);
        if (!m.matches()) return null;
        String rest = m.group(4);
        int cut = commentStart(rest);
        String value = rest.substring(0, cut);
        String stripped = value.stripTrailing();
        return new Entry(m.group(1), m.group(2), m.group(3), stripped, rest.substring(stripped.length()));
    }

    /** Where a trailing {@code # comment} starts in a value: a '#' after whitespace, outside quotes. */
    private static int commentStart(String rest) {
        boolean quoted = false;
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (c == '#' && !quoted && i > 0 && Character.isWhitespace(rest.charAt(i - 1))) return i;
        }
        return rest.length();
    }

    /** Splits a value into arguments: whitespace separated, double quotes group and are removed. */
    static List<String> arguments(String value) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false, any = false;
        for (char c : value.toCharArray()) {
            if (c == '"') { quoted = !quoted; any = true; }
            else if (Character.isWhitespace(c) && !quoted) {
                if (any) out.add(cur.toString());
                cur.setLength(0);
                any = false;
            } else { cur.append(c); any = true; }
        }
        if (any) out.add(cur.toString());
        return out;
    }

    static boolean isConcrete(String pattern) {
        return !pattern.isEmpty() && pattern.chars().noneMatch(c -> c == '*' || c == '?' || c == '!');
    }

    private static boolean isComment(Line line) {
        return line.text().strip().startsWith("#");
    }

    List<Block> blocks() {
        List<Integer> headers = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Entry e = entry(lines.get(i).text());
            if (e != null && (e.keyword().equalsIgnoreCase("host") || e.keyword().equalsIgnoreCase("match"))) headers.add(i);
        }
        List<Integer> starts = new ArrayList<>();
        int limit = 0;
        for (int h : headers) {
            int s = h;
            while (s - 1 >= limit && isComment(lines.get(s - 1))) s--;
            starts.add(s);
            limit = h + 1;
        }
        List<Block> out = new ArrayList<>();
        for (int k = 0; k < headers.size(); k++) {
            int h = headers.get(k);
            Entry e = entry(lines.get(h).text());
            int end = k + 1 < headers.size() ? starts.get(k + 1) : lines.size();
            String kw = e.keyword().toLowerCase(Locale.ROOT);
            out.add(new Block(starts.get(k), h, end, kw, arguments(e.value())));
        }
        return out;
    }

    List<SshAlias> aliases() {
        List<SshAlias> out = new ArrayList<>();
        for (Block b : blocks()) if (b.isAlias()) out.add(view(b));
        return out;
    }

    private SshAlias view(Block b) {
        SshAlias a = new SshAlias();
        a.alias = b.patterns().get(0);
        a.originalAlias = a.alias;
        a.hostName = firstValue(b, "HostName");
        a.user = firstValue(b, "User");
        a.identityFile = firstValue(b, "IdentityFile");
        a.identitiesOnly = "yes".equalsIgnoreCase(firstValue(b, "IdentitiesOnly"));
        List<String> comment = new ArrayList<>();
        for (int i = b.commentStart(); i < b.header(); i++) {
            String t = lines.get(i).text().strip().substring(1);
            comment.add(t.startsWith(" ") ? t.substring(1) : t);
        }
        a.comment = String.join("\n", comment);
        return a;
    }

    private String firstValue(Block b, String keyword) {
        int i = find(b, keyword);
        if (i < 0) return "";
        List<String> args = arguments(entry(lines.get(i).text()).value());
        return args.isEmpty() ? "" : args.get(0);
    }

    private int find(Block b, String keyword) {
        for (int i = b.header() + 1; i < b.end(); i++) {
            Entry e = entry(lines.get(i).text());
            if (e != null && e.keyword().equalsIgnoreCase(keyword)) return i;
        }
        return -1;
    }

    /** Header lines of everything that is not an editable alias, e.g. {@code Host *}, {@code Match all}. */
    List<String> otherBlocks() {
        List<String> out = new ArrayList<>();
        for (Block b : blocks()) if (!b.isAlias()) out.add(lines.get(b.header()).text().strip());
        return out;
    }

    /** Arguments of every {@code Include}, wherever it appears. */
    List<String> includes() {
        List<String> out = new ArrayList<>();
        for (Line line : lines) {
            Entry e = entry(line.text());
            if (e != null && e.keyword().equalsIgnoreCase("include")) out.addAll(arguments(e.value()));
        }
        return out;
    }

    /** IdentityFile values outside editable alias blocks (global section, wildcard and Match blocks). */
    List<String> identityFilesOutsideAliases() {
        List<Block> blocks = blocks();
        boolean[] inAlias = new boolean[lines.size()];
        for (Block b : blocks) if (b.isAlias()) Arrays.fill(inAlias, b.header(), b.end(), true);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (inAlias[i]) continue;
            Entry e = entry(lines.get(i).text());
            if (e != null && e.keyword().equalsIgnoreCase("identityfile")) {
                List<String> args = arguments(e.value());
                if (!args.isEmpty()) out.add(args.get(0));
            }
        }
        return out;
    }

    // ---- editing ---------------------------------------------------------------------------------

    private Block block(String alias) {
        for (Block b : blocks()) if (b.isAlias() && b.patterns().get(0).equals(alias)) return b;
        throw new IllegalStateException("No Host " + alias + " in the SSH config");
    }

    /** Applies the fields that differ between {@code before} and {@code after} to the alias's block. */
    void update(SshAlias before, SshAlias after) {
        String alias = before.alias;
        if (!before.comment.equals(after.comment)) setComment(block(alias), after.comment);
        if (!before.alias.equals(after.alias)) {
            int h = block(alias).header();
            Entry e = entry(lines.get(h).text());
            replace(h, e.withValue(quote(after.alias)).render());
            alias = after.alias;
        }
        if (!before.hostName.equals(after.hostName)) setValue(alias, "HostName", after.hostName);
        if (!before.user.equals(after.user)) setValue(alias, "User", after.user);
        if (!before.identityFile.equals(after.identityFile)) setValue(alias, "IdentityFile", after.identityFile);
        if (before.identitiesOnly != after.identitiesOnly) setValue(alias, "IdentitiesOnly", after.identitiesOnly ? "yes" : "");
    }

    /**
     * Adds a block for the alias after the last concrete Host block but before trailing catch-all blocks
     * ({@code Host *}, {@code Match}): ssh takes the first value it finds, so defaults must stay last.
     */
    void add(SshAlias a) {
        String indent = bodyIndent();
        List<String> block = new ArrayList<>();
        for (String c : commentLines(a.comment)) block.add(c);
        block.add("Host " + quote(a.alias));
        if (!a.hostName.isBlank()) block.add(indent + "HostName " + quote(a.hostName));
        if (!a.user.isBlank()) block.add(indent + "User " + quote(a.user));
        if (!a.identityFile.isBlank()) block.add(indent + "IdentityFile " + quote(a.identityFile));
        if (a.identitiesOnly) block.add(indent + "IdentitiesOnly yes");

        List<Block> blocks = blocks();
        int k = blocks.size();
        while (k > 0 && !(blocks.get(k - 1).isHost() && blocks.get(k - 1).patterns().stream().allMatch(SshConfigFile::isConcrete))) k--;
        if (k == blocks.size()) {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).text().isBlank()) block.add(0, "");
            insert(lines.size(), block);
        } else {
            block.add("");
            insert(blocks.get(k).commentStart(), block);
        }
    }

    /** Removes the alias's block with its leading comments and the blank lines that follow it. */
    void remove(String alias) {
        Block b = block(alias);
        boolean last = b.end() == lines.size();
        String finalEol = last && !lines.isEmpty() ? lines.get(lines.size() - 1).eol() : null;
        lines.subList(b.commentStart(), b.end()).clear();
        if (last) {
            while (!lines.isEmpty() && lines.get(lines.size() - 1).text().isBlank()) lines.remove(lines.size() - 1);
            if (!lines.isEmpty()) {
                Line l = lines.get(lines.size() - 1);
                lines.set(lines.size() - 1, new Line(l.text(), finalEol));
            }
        }
    }

    private void setComment(Block b, String comment) {
        lines.subList(b.commentStart(), b.header()).clear();
        insert(b.commentStart(), commentLines(comment));
    }

    private void setValue(String alias, String keyword, String value) {
        Block b = block(alias);
        int i = find(b, keyword);
        if (i >= 0) {
            if (value.isBlank()) lines.remove(i);
            else replace(i, entry(lines.get(i).text()).withValue(quote(value)).render());
            return;
        }
        if (value.isBlank()) return;
        int at = b.header() + 1;
        String indent = null;
        for (int j = b.header() + 1; j < b.end(); j++) {
            Entry e = entry(lines.get(j).text());
            if (e != null) {
                at = j + 1;
                if (indent == null) indent = e.indent();
            }
        }
        if (indent == null) indent = entry(lines.get(b.header()).text()).indent() + DEFAULT_INDENT;
        insert(at, List.of(indent + keyword + " " + quote(value)));
    }

    private String bodyIndent() {
        for (Block b : blocks()) {
            for (int j = b.header() + 1; j < b.end(); j++) {
                Entry e = entry(lines.get(j).text());
                if (e != null) return e.indent();
            }
        }
        return DEFAULT_INDENT;
    }

    private static List<String> commentLines(String comment) {
        List<String> out = new ArrayList<>();
        if (comment == null || comment.isBlank()) return out;
        for (String c : comment.split("\\R", -1)) out.add(c.isBlank() ? "#" : "# " + c.strip());
        return out;
    }

    static String quote(String value) {
        return value.chars().anyMatch(Character::isWhitespace) ? "\"" + value + "\"" : value;
    }

    private void replace(int index, String text) {
        lines.set(index, new Line(text, lines.get(index).eol()));
    }

    /** Inserts new lines; a last line that had no terminator gets one so nothing runs together. */
    private void insert(int index, List<String> texts) {
        if (texts.isEmpty()) return;
        if (index == lines.size()) {
            boolean hadFinalEol = lines.isEmpty() || !lines.get(lines.size() - 1).eol().isEmpty();
            if (!lines.isEmpty() && !hadFinalEol) {
                Line l = lines.get(lines.size() - 1);
                lines.set(lines.size() - 1, new Line(l.text(), eol));
            }
            for (int i = 0; i < texts.size(); i++) {
                boolean lastNew = i == texts.size() - 1;
                lines.add(new Line(texts.get(i), lastNew && !hadFinalEol ? "" : eol));
            }
            return;
        }
        List<Line> added = new ArrayList<>();
        for (String t : texts) added.add(new Line(t, eol));
        lines.addAll(index, added);
    }
}
