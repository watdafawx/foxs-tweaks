package dev.watdafawx.foxstweaks.client.datawb;

import com.google.gson.JsonObject;

/** The editor's fields as typed. Compared with the saved trade's form to know whether there is a draft. */
record TradeForm(String aItem, String aCount, String bItem, String bCount, String outItem, String outCount,
                 String uses, String xp, String multiplier) {
    static final TradeForm NEW = new TradeForm("minecraft:emerald", "1", "", "1", "", "1", "12", "2", "0.05");

    /** From the server's trade JSON ({@code costA}, {@code costB}, {@code result}, numbers). */
    static TradeForm of(JsonObject trade) {
        JsonObject a = trade.getAsJsonObject("costA"), out = trade.getAsJsonObject("result");
        JsonObject b = trade.has("costB") ? trade.getAsJsonObject("costB") : null;
        return new TradeForm(a.get("item").getAsString(), a.get("count").getAsString(),
                b == null ? "" : b.get("item").getAsString(), b == null ? "1" : b.get("count").getAsString(),
                out.get("item").getAsString(), out.get("count").getAsString(),
                trade.get("maxUses").getAsString(), trade.get("xp").getAsString(),
                number(trade.get("priceMultiplier").getAsFloat()));
    }

    private static String number(float f) {
        return f == Math.rint(f) ? Integer.toString((int) f) : Float.toString(f);
    }

    String get(int field) {
        return switch (field) {
            case 0 -> aItem;
            case 1 -> aCount;
            case 2 -> bItem;
            case 3 -> bCount;
            case 4 -> outItem;
            case 5 -> outCount;
            case 6 -> uses;
            case 7 -> xp;
            default -> multiplier;
        };
    }

    TradeForm with(int field, String v) {
        return new TradeForm(field == 0 ? v : aItem, field == 1 ? v : aCount, field == 2 ? v : bItem, field == 3 ? v : bCount,
                field == 4 ? v : outItem, field == 5 ? v : outCount, field == 6 ? v : uses, field == 7 ? v : xp,
                field == 8 ? v : multiplier);
    }

    /** What the server reads; typed item names become ids. An empty second cost is left out. */
    JsonObject json() {
        JsonObject o = new JsonObject();
        o.add("costA", side(aItem, aCount));

        if (!bItem.isBlank())
            o.add("costB", side(bItem, bCount));

        o.add("result", side(outItem, outCount));
        o.addProperty("maxUses", uses.trim());
        o.addProperty("xp", xp.trim());
        o.addProperty("priceMultiplier", multiplier.trim());
        return o;
    }

    private static JsonObject side(String item, String count) {
        JsonObject o = new JsonObject();
        o.addProperty("item", TradeItems.resolve(item));
        o.addProperty("count", count.trim());
        return o;
    }
}
