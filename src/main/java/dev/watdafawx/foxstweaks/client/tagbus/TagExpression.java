package dev.watdafawx.foxstweaks.client.tagbus;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ExtendedAE's tag filter language, read the way its {@code TagPriorityList} + {@code TagExpParserV2} (2.2.44) read it,
 * but keeping where every token came from so the editor can colour it, underline mistakes and edit single terms.
 *
 * <p>What the bus does with a filter string, in order (and what this class repeats):
 * <ol>
 * <li>every whitespace character is removed ({@code replaceAll("\\s+", "")}): spaces and new lines are cosmetic,
 * and two terms with only a space between them become ONE term ({@code c:ingots c:gems} = {@code c:ingotsc:gems});</li>
 * <li>{@code &&} becomes {@code &} and {@code ||} becomes {@code |} (left to right, non-overlapping);</li>
 * <li>runs of tag characters ({@code [a-z0-9_\-./:*]}) are terms; {@code & | ^ ! ( )} are operators; anything
 * else is dropped (but still ends a term);</li>
 * <li>precedence {@code !} (right) > {@code &} > {@code ^} > {@code |}; an expression with any structural error
 * is invalid, and an invalid active list makes the bus accept NOTHING.</li>
 * </ol>
 * A term matches an item when it equals one of the item's strings, or the term with every {@code *} turned into
 * {@code .*} matches one as a regex (so {@code .} also matches any character). An item's strings are its item tags,
 * its block's tags when it is a block item, and its own id; a fluid's are its tags and id. Nothing else (chemicals,
 * mana...) is ever matched.
 */
public final class TagExpression {
    /** The vanilla filter box's character set ({@code GuiTagStorageBus.ORE_DICTIONARY_FILTER}). */
    public static final String ALLOWED = "0123456789abcdefghijklmnopqrstuvwxyz* &|^!():/_.\n";
    /** The vanilla box's {@code setMaxLength}. */
    public static final int MAX_LENGTH = 1024;

    public enum Kind {
        TAG, AND, OR, XOR, NOT, LP, RP
    }

    /**
     * One token. {@code start}/{@code end} cover it in the original text (end exclusive; a glued term spans the
     * whitespace inside it). {@code text} is what the bus sees (whitespace removed). {@code glued} marks a term the
     * bus built from pieces separated by whitespace.
     */
    public record Token(Kind kind, int start, int end, String text, boolean glued) {
        public boolean isBinary() {
            return kind == Kind.AND || kind == Kind.OR || kind == Kind.XOR;
        }
    }

    public enum Severity {
        ERROR, WARNING
    }

    /** A problem at a text range. {@code key} is a lang key under {@code foxstweaks.tagbus.problem.}; {@code arg} fills %s. */
    public record Problem(Severity severity, int start, int end, String key, String arg) {
    }

    /** Evaluation tree. */
    public sealed interface Node permits Term, Not, Bin {
    }

    public record Term(Token token, Pattern regex) implements Node {
    }

    public record Not(Node inner) implements Node {
    }

    public record Bin(Kind op, Node left, Node right) implements Node {
    }

    private final String source;
    private final List<Token> tokens;
    private final List<Problem> problems = new ArrayList<>();
    private final Node root;
    private final boolean blank;

    private TagExpression(String source) {
        this.source = source;
        StringBuilder stripped = new StringBuilder();

        for (int i = 0; i < source.length(); i++)
            if (!Character.isWhitespace(source.charAt(i)))
                stripped.append(source.charAt(i));

        // TagPriorityList: blank after removing whitespace = this list is off.
        this.blank = stripped.isEmpty();
        this.tokens = tokenize(source, problems);
        this.root = blank ? null : new Parser(tokens, source.length(), problems).parse();
    }

    public static TagExpression parse(String text) {
        return new TagExpression(text == null ? "" : text);
    }

    public String source() {
        return source;
    }

    public List<Token> tokens() {
        return tokens;
    }

    /** Structural errors and lint warnings, in text order of discovery. */
    public List<Problem> problems() {
        return problems;
    }

    /** True when the list is off (nothing but whitespace). */
    public boolean blank() {
        return blank;
    }

    /** True when the bus can evaluate it (not blank, no structural error). */
    public boolean valid() {
        return root != null;
    }

    public Node root() {
        return root;
    }

    public boolean hasErrors() {
        return problems.stream().anyMatch(p -> p.severity == Severity.ERROR);
    }

    public void addProblem(Problem p) {
        problems.add(p);
    }

    /** 1 true, -1 false, 0 invalid - the bus's own eval codes. */
    public int eval(String[] inputs) {
        if (root == null)
            return 0;

        return eval(root, inputs) ? 1 : -1;
    }

    private static boolean eval(Node n, String[] inputs) {
        if (n instanceof Term t)
            return matches(t, inputs);

        if (n instanceof Not not)
            return !eval(not.inner(), inputs);

        Bin b = (Bin) n;
        boolean l = eval(b.left(), inputs);
        boolean r = eval(b.right(), inputs);
        return switch (b.op()) {
            case AND -> l && r;
            case OR -> l || r;
            default -> l ^ r;
        };
    }

    /** ExtendedAE's {@code checkTag}: "*", equal, or the term as a regex with * -> .*, against any input. */
    public static boolean matches(Term t, String[] inputs) {
        String p = t.token().text();

        if (p.equals("*"))
            return inputs.length > 0;

        for (String s : inputs)
            if (s.equals(p) || (t.regex() != null && t.regex().matcher(s).matches()))
                return true;

        return false;
    }

    public static Pattern regex(String term) {
        try {
            return Pattern.compile(term.replace("*", ".*"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** {@code ResourceLocation.validPathChar} plus ':' and '*'. */
    public static boolean tagChar(char c) {
        return c == '_' || c == '-' || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '/' || c == '.' || c == ':' || c == '*';
    }

    public static boolean allowed(char c) {
        return ALLOWED.indexOf(c) >= 0;
    }

    /**
     * What a typed or pasted character becomes in the box: upper case is lowered, '-' (valid in ids but blocked by the
     * vanilla box) becomes '.', which the bus reads as "any character"; '\r' and tabs become nothing / a space.
     * Returns 0 when the character cannot be stored at all.
     */
    public static char normalize(char c) {
        if (c >= 'A' && c <= 'Z')
            return Character.toLowerCase(c);

        if (c == '-')
            return '.';

        if (c == '\t')
            return ' ';

        return allowed(c) ? c : 0;
    }

    /** {@link #normalize} over a whole string; {@code dropped[0]} gets the number of characters that could not be kept. */
    public static String sanitize(String in, int[] dropped) {
        StringBuilder b = new StringBuilder(in.length());

        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);

            if (c == '\r')
                continue;

            char n = normalize(c);

            if (n == 0) {
                if (dropped != null)
                    dropped[0]++;
                continue;
            }

            b.append(n);
        }

        return b.toString();
    }

    /** A tag or id as the bus can store it ('-' -> '.'). */
    public static String storable(String id) {
        return id.replace('-', '.');
    }

    // ---- tokenizer ----

    private static List<Token> tokenize(String src, List<Problem> problems) {
        // 1. the non-whitespace characters with their original positions
        int n = src.length();
        char[] cs = new char[n];
        int[] at = new int[n];
        int m = 0;

        for (int i = 0; i < n; i++) {
            char c = src.charAt(i);

            if (Character.isWhitespace(c))
                continue;

            cs[m] = c;
            at[m] = i;
            m++;
        }

        // 2. "&&" -> "&", then "||" -> "|" (String.replace: left to right, non-overlapping)
        boolean[] drop = new boolean[m];

        for (char op : new char[] {'&', '|'}) {
            int i = 0;

            while (i < m) {
                if (drop[i] || cs[i] != op) {
                    i++;
                    continue;
                }

                int j = next(drop, i + 1, m);

                if (j < m && cs[j] == op) {
                    drop[j] = true;
                    i = next(drop, j + 1, m);
                } else
                    i = j;
            }
        }

        // 3. terms and operators
        List<Token> out = new ArrayList<>();
        int termStart = -1;
        StringBuilder term = new StringBuilder();
        boolean glued = false;
        int lastAt = -1;

        for (int k = 0; k <= m; k++) {
            if (k < m && drop[k])
                continue;

            char c = k < m ? cs[k] : ' ';

            if (k < m && tagChar(c)) {
                if (termStart < 0) {
                    termStart = at[k];
                    glued = false;
                } else if (at[k] != lastAt + 1)
                    glued = true;

                term.append(c);
                lastAt = at[k];
                continue;
            }

            if (termStart >= 0) {
                out.add(new Token(Kind.TAG, termStart, lastAt + 1, term.toString(), glued));
                term.setLength(0);
                termStart = -1;
            }

            if (k == m)
                break;

            Kind kind = switch (c) {
                case '&' -> Kind.AND;
                case '|' -> Kind.OR;
                case '^' -> Kind.XOR;
                case '!' -> Kind.NOT;
                case '(' -> Kind.LP;
                case ')' -> Kind.RP;
                default -> null;
            };

            if (kind == null) {
                problems.add(new Problem(Severity.WARNING, at[k], at[k] + 1, "char", String.valueOf(c)));
                continue;
            }

            // A collapsed "&&" covers both characters.
            int end = at[k] + 1;
            int j = k + 1;

            while (j < m && drop[j]) {
                end = at[j] + 1;
                j++;
            }

            out.add(new Token(kind, at[k], end, String.valueOf(c), false));
        }

        for (Token t : out)
            if (t.kind == Kind.TAG && t.glued)
                problems.add(new Problem(Severity.WARNING, t.start, t.end, "glued", t.text));

        return out;
    }

    private static int next(boolean[] drop, int i, int m) {
        while (i < m && drop[i])
            i++;

        return i;
    }

    // ---- parser: same grammar as ExtendedAE's shunting-yard with its token-order checks ----

    private static final class Parser {
        private final List<Token> tokens;
        private final int textEnd;
        private final List<Problem> problems;
        private int pos;
        private boolean failed;

        Parser(List<Token> tokens, int textEnd, List<Problem> problems) {
            this.tokens = tokens;
            this.textEnd = textEnd;
            this.problems = problems;
        }

        Node parse() {
            // Unmatched parentheses are reported on their own, all of them, so the editor can mark each one.
            int depth = 0;
            List<Token> open = new ArrayList<>();

            for (Token t : tokens) {
                if (t.kind == Kind.LP)
                    open.add(t);
                else if (t.kind == Kind.RP) {
                    if (open.isEmpty())
                        fail(t.start, t.end, "unopened", null);
                    else
                        open.remove(open.size() - 1);
                }
            }

            for (Token t : open)
                fail(t.start, t.end, "unclosed", null);

            if (failed)
                return null;

            if (tokens.isEmpty()) {
                // Only dropped characters: ExtendedAE compiles that to "always false".
                fail(0, textEnd, "empty", null);
                return null;
            }

            Node n = or();

            if (!failed && pos < tokens.size()) {
                Token t = tokens.get(pos);
                fail(t.start, t.end, t.kind == Kind.TAG ? "missingOp" : "unexpected", t.text);
            }

            return failed ? null : n;
        }

        private Node or() {
            Node l = xor();

            while (!failed && peek(Kind.OR)) {
                pos++;
                l = new Bin(Kind.OR, l, xor());
            }

            return l;
        }

        private Node xor() {
            Node l = and();

            while (!failed && peek(Kind.XOR)) {
                pos++;
                l = new Bin(Kind.XOR, l, and());
            }

            return l;
        }

        private Node and() {
            Node l = unary();

            while (!failed && peek(Kind.AND)) {
                pos++;
                l = new Bin(Kind.AND, l, unary());
            }

            return l;
        }

        private Node unary() {
            if (failed)
                return null;

            if (peek(Kind.NOT)) {
                pos++;
                return new Not(unary());
            }

            return primary();
        }

        private Node primary() {
            if (failed)
                return null;

            if (pos >= tokens.size()) {
                Token prev = tokens.get(tokens.size() - 1);
                fail(prev.start, prev.end, "missingTerm", prev.text);
                return null;
            }

            Token t = tokens.get(pos);

            if (t.kind == Kind.TAG) {
                pos++;
                return new Term(t, regex(t.text));
            }

            if (t.kind == Kind.LP) {
                pos++;

                if (peek(Kind.RP)) {
                    fail(t.start, tokens.get(pos).end, "emptyParens", null);
                    return null;
                }

                Node inner = or();

                if (failed)
                    return null;

                if (!peek(Kind.RP)) {
                    fail(t.start, t.end, "unclosed", null);
                    return null;
                }

                pos++;
                return inner;
            }

            fail(t.start, t.end, t.isBinary() ? "missingTerm" : "unexpected", t.text);
            return null;
        }

        private boolean peek(Kind k) {
            return pos < tokens.size() && tokens.get(pos).kind == k;
        }

        private void fail(int start, int end, String key, String arg) {
            failed = true;
            problems.add(new Problem(Severity.ERROR, start, end, key, arg));
        }
    }

    // ---- editing helpers (used by the chip view and the drop picker) ----

    /** The text range of term {@code i} (a TAG token index) including the '!'s directly in front of it. */
    public int[] unitRange(int tagIndex) {
        int s = tagIndex;

        while (s > 0 && tokens.get(s - 1).kind == Kind.NOT)
            s--;

        return new int[] {tokens.get(s).start, tokens.get(tagIndex).end};
    }

    /** Lowest-precedence operator at paren depth 0, or null when there is none (a single term). */
    public Kind topOperator() {
        int depth = 0;
        Kind best = null;

        for (Token t : tokens) {
            if (t.kind == Kind.LP)
                depth++;
            else if (t.kind == Kind.RP)
                depth--;
            else if (depth == 0 && t.isBinary() && (best == null || rank(t.kind) < rank(best)))
                best = t.kind;
        }

        return best;
    }

    /** Binding strength: OR 0 < XOR 1 < AND 2. */
    public static int rank(Kind k) {
        return switch (k) {
            case OR -> 0;
            case XOR -> 1;
            case AND -> 2;
            default -> 3;
        };
    }

    public static String symbol(Kind k) {
        return switch (k) {
            case AND -> "&";
            case OR -> "|";
            case XOR -> "^";
            case NOT -> "!";
            case LP -> "(";
            case RP -> ")";
            default -> "";
        };
    }

    /**
     * Appends terms to an expression, joined by {@code op}. The old expression keeps its meaning: it is wrapped in
     * parentheses when its weakest top-level operator binds less tightly than {@code op}; several new terms are
     * grouped the same way.
     */
    public static String append(String existing, List<String> terms, Kind op) {
        if (terms.isEmpty())
            return existing;

        String sym = " " + symbol(op) + " ";
        String joined = String.join(sym, terms);
        String old = existing.strip();

        if (old.isEmpty())
            return joined;

        TagExpression e = parse(old);
        Kind top = e.topOperator();

        if (top != null && rank(top) < rank(op))
            old = "(" + old + ")";

        return old + sym + joined;
    }
}
