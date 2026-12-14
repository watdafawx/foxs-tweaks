package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Small parser and evaluator for Bedrock / GeckoLib Molang numeric expressions used in animation keyframes.
 *
 * <p>Supports numeric literals, unary {@code +/-}, binary {@code + - * /}, parentheses, {@code query.anim_time}
 * ({@code q.anim_time}), {@code math.pi}, and common {@code math.*} functions ({@code sin}, {@code cos}, {@code tan},
 * {@code abs}, {@code floor}, {@code ceil}, {@code round}, {@code sqrt}, {@code pow}, {@code min}, {@code max},
 * {@code clamp}, {@code lerp}). In Bedrock Molang, {@code math.sin}, {@code math.cos}, and {@code math.tan} take
 * degrees. Anything else throws {@link IllegalArgumentException} so callers can skip and warn cleanly.
 */
final class MolangExpr {
    @FunctionalInterface
    private interface Node {
        double eval(double animTime);
    }

    private final Node root;
    private final boolean usesTime;

    private MolangExpr(Node root, boolean usesTime) {
        this.root = root;
        this.usesTime = usesTime;
    }

    static MolangExpr constant(double value) {
        return new MolangExpr(t -> value, false);
    }

    static MolangExpr parse(String text) {
        if (text == null)
            throw new IllegalArgumentException("Empty Molang expression");
        String trimmed = text.trim();
        if (trimmed.isEmpty())
            throw new IllegalArgumentException("Empty Molang expression");
        Parser parser = new Parser(trimmed);
        Node node = parser.parseExpression();
        parser.skipSpaces();
        if (parser.pos < parser.len)
            throw new IllegalArgumentException("Unexpected token at '" + trimmed.substring(parser.pos) + "'");
        return new MolangExpr(node, parser.usesTime);
    }

    boolean usesTime() {
        return this.usesTime;
    }

    double eval(double animTime) {
        double v = this.root.eval(animTime);
        return Double.isFinite(v) ? v : 0.0;
    }

    private static final class Parser {
        private final String s;
        private final int len;
        private int pos;
        private boolean usesTime;

        Parser(String s) {
            this.s = s;
            this.len = s.length();
        }

        private void skipSpaces() {
            while (this.pos < this.len && Character.isWhitespace(this.s.charAt(this.pos)))
                this.pos++;
        }

        private boolean eat(char c) {
            skipSpaces();
            if (this.pos < this.len && this.s.charAt(this.pos) == c) {
                this.pos++;
                return true;
            }
            return false;
        }

        Node parseExpression() {
            Node left = parseTerm();
            while (true) {
                skipSpaces();
                if (this.pos >= this.len)
                    return left;
                char c = this.s.charAt(this.pos);
                if (c == '+') {
                    this.pos++;
                    Node a = left, b = parseTerm();
                    left = t -> a.eval(t) + b.eval(t);
                } else if (c == '-') {
                    this.pos++;
                    Node a = left, b = parseTerm();
                    left = t -> a.eval(t) - b.eval(t);
                } else {
                    return left;
                }
            }
        }

        private Node parseTerm() {
            Node left = parseUnary();
            while (true) {
                skipSpaces();
                if (this.pos >= this.len)
                    return left;
                char c = this.s.charAt(this.pos);
                if (c == '*') {
                    this.pos++;
                    Node a = left, b = parseUnary();
                    left = t -> a.eval(t) * b.eval(t);
                } else if (c == '/') {
                    this.pos++;
                    Node a = left, b = parseUnary();
                    left = t -> {
                        double denom = b.eval(t);
                        return Math.abs(denom) < 1.0E-12 ? 0.0 : a.eval(t) / denom;
                    };
                } else {
                    return left;
                }
            }
        }

        private Node parseUnary() {
            skipSpaces();
            if (this.pos < this.len) {
                char c = this.s.charAt(this.pos);
                if (c == '+') {
                    this.pos++;
                    return parseUnary();
                }
                if (c == '-') {
                    this.pos++;
                    Node inner = parseUnary();
                    return t -> -inner.eval(t);
                }
            }
            return parsePrimary();
        }

        private Node parsePrimary() {
            skipSpaces();
            if (this.pos >= this.len)
                throw new IllegalArgumentException("Unexpected end of Molang expression");
            char c = this.s.charAt(this.pos);
            if (c == '(') {
                this.pos++;
                Node inner = parseExpression();
                if (!eat(')'))
                    throw new IllegalArgumentException("Missing ')'");
                return inner;
            }
            if ((c >= '0' && c <= '9') || c == '.')
                return parseNumber();
            if (Character.isLetter(c) || c == '_')
                return parseIdentifier();
            throw new IllegalArgumentException("Unexpected character '" + c + "'");
        }

        private Node parseNumber() {
            int start = this.pos;
            boolean dot = false;
            while (this.pos < this.len) {
                char c = this.s.charAt(this.pos);
                if (c >= '0' && c <= '9') {
                    this.pos++;
                } else if (c == '.' && !dot) {
                    dot = true;
                    this.pos++;
                } else {
                    break;
                }
            }
            if (this.pos < this.len && (this.s.charAt(this.pos) == 'e' || this.s.charAt(this.pos) == 'E')) {
                int expStart = this.pos++;
                if (this.pos < this.len && (this.s.charAt(this.pos) == '+' || this.s.charAt(this.pos) == '-'))
                    this.pos++;
                int digits = this.pos;
                while (this.pos < this.len && Character.isDigit(this.s.charAt(this.pos)))
                    this.pos++;
                if (this.pos == digits)
                    this.pos = expStart;
            }
            String token = this.s.substring(start, this.pos);
            try {
                double val = Double.parseDouble(token);
                if (!Double.isFinite(val))
                    throw new IllegalArgumentException("Non-finite number: " + token);
                return t -> val;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Bad number: " + token);
            }
        }

        private Node parseIdentifier() {
            int start = this.pos;
            while (this.pos < this.len) {
                char c = this.s.charAt(this.pos);
                if (Character.isLetterOrDigit(c) || c == '_' || c == '.')
                    this.pos++;
                else
                    break;
            }
            String name = this.s.substring(start, this.pos).toLowerCase(Locale.ROOT);
            if (eat('(')) {
                List<Node> args = new ArrayList<>();
                if (!eat(')')) {
                    args.add(parseExpression());
                    while (eat(','))
                        args.add(parseExpression());
                    if (!eat(')'))
                        throw new IllegalArgumentException("Missing ')' after " + name);
                }
                return function(name, args);
            }
            if (name.equals("query.anim_time") || name.equals("q.anim_time")) {
                this.usesTime = true;
                return t -> t;
            }
            if (name.equals("math.pi") || name.equals("pi"))
                return t -> Math.PI;
            throw new IllegalArgumentException("Unsupported Molang variable: " + name);
        }

        private static Node function(String name, List<Node> args) {
            return switch (name) {
                case "math.sin", "sin" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.sin(Math.toRadians(a.eval(t)));
                }
                case "math.cos", "cos" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.cos(Math.toRadians(a.eval(t)));
                }
                case "math.tan", "tan" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.tan(Math.toRadians(a.eval(t)));
                }
                case "math.abs", "abs" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.abs(a.eval(t));
                }
                case "math.floor", "floor" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.floor(a.eval(t));
                }
                case "math.ceil", "ceil" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.ceil(a.eval(t));
                }
                case "math.round", "round" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.rint(a.eval(t));
                }
                case "math.sqrt", "sqrt" -> {
                    requireArgs(name, args, 1);
                    Node a = args.get(0);
                    yield t -> Math.sqrt(Math.max(0.0, a.eval(t)));
                }
                case "math.pow", "pow" -> {
                    requireArgs(name, args, 2);
                    Node a = args.get(0), b = args.get(1);
                    yield t -> Math.pow(a.eval(t), b.eval(t));
                }
                case "math.min", "min" -> {
                    requireArgs(name, args, 2);
                    Node a = args.get(0), b = args.get(1);
                    yield t -> Math.min(a.eval(t), b.eval(t));
                }
                case "math.max", "max" -> {
                    requireArgs(name, args, 2);
                    Node a = args.get(0), b = args.get(1);
                    yield t -> Math.max(a.eval(t), b.eval(t));
                }
                case "math.clamp", "clamp" -> {
                    requireArgs(name, args, 3);
                    Node x = args.get(0), lo = args.get(1), hi = args.get(2);
                    yield t -> Math.max(lo.eval(t), Math.min(hi.eval(t), x.eval(t)));
                }
                case "math.lerp", "lerp" -> {
                    requireArgs(name, args, 3);
                    Node a = args.get(0), b = args.get(1), f = args.get(2);
                    yield t -> {
                        double av = a.eval(t);
                        return av + (b.eval(t) - av) * f.eval(t);
                    };
                }
                default -> throw new IllegalArgumentException("Unsupported Molang function: " + name);
            };
        }

        private static void requireArgs(String name, List<Node> args, int expected) {
            if (args.size() != expected)
                throw new IllegalArgumentException(name + " expects " + expected + " argument(s)");
        }
    }
}
