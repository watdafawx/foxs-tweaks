package dev.watdafawx.foxstweaks.wires;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.DyeColor;

/**
 * One named network: who may edit it, how it looks, which others it is linked to, and its own graph. Networks exchange nothing with
 * each other unless one is linked in the other's chart. Who may do what is decided in {@link WireAccess}, changes go through
 * {@link WireManage}.
 */
public final class WireNet {
    public static final int NAME_LENGTH = 32, MAX_MEMBERS = 100, MAX_LINKS = 32;

    /**
     * Another network whose boxes may be used here.
     *
     * @param by   who made the link: it works as long as they can edit both networks
     * @param name what the other network was called then, for when it is gone
     */
    public record Link(UUID by, String byName, String name) {
        static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("by").forGetter(Link::by),
                Codec.STRING.fieldOf("byName").forGetter(Link::byName),
                Codec.STRING.fieldOf("name").forGetter(Link::name))
                .apply(i, Link::new));
    }

    static final Codec<WireNet> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(n -> n.id),
            Codec.STRING.fieldOf("name").forGetter(n -> n.name),
            DyeColor.CODEC.fieldOf("color").forGetter(n -> n.color),
            UUIDUtil.STRING_CODEC.fieldOf("owner").forGetter(n -> n.owner),
            Codec.STRING.fieldOf("ownerName").forGetter(n -> n.ownerName),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.STRING).fieldOf("members").forGetter(n -> n.members),
            Codec.BOOL.fieldOf("everyone").forGetter(n -> n.everyone),
            Codec.BOOL.optionalFieldOf("team", false).forGetter(n -> n.team),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Link.CODEC).fieldOf("links").forGetter(n -> n.links),
            WireGraph.CODEC.fieldOf("graph").forGetter(n -> n.graph))
            .apply(i, WireNet::new));

    public final UUID id, owner;
    public final String ownerName;
    public final WireGraph graph;
    /** Who was invited, with the name they had then: it is shown while they are offline. */
    public final Map<UUID, String> members = new LinkedHashMap<>();
    public final Map<UUID, Link> links = new LinkedHashMap<>();
    private String name;
    private DyeColor color;
    private boolean everyone, team;
    private int revision;

    WireNet(UUID id, String name, DyeColor color, UUID owner, String ownerName) {
        this(id, name, color, owner, ownerName, Map.of(), false, false, Map.of(), new WireGraph());
    }

    private WireNet(UUID id, String name, DyeColor color, UUID owner, String ownerName, Map<UUID, String> members, boolean everyone, boolean team,
            Map<UUID, Link> links, WireGraph graph) {
        this.id = id;
        this.name = name;
        this.color = color;
        this.owner = owner;
        this.ownerName = ownerName;
        this.members.putAll(members);
        this.everyone = everyone;
        this.team = team;
        this.links.putAll(links);
        this.graph = graph;
    }

    /** What a player typed, without formatting codes and not longer than allowed. */
    static String clean(String typed, int length) {
        var text = StringUtil.filterText(typed).strip();
        return text.length() > length ? text.substring(0, length).strip() : text;
    }

    public String name() {
        return name;
    }

    public DyeColor color() {
        return color;
    }

    /** Everyone on the server may edit it. */
    public boolean everyone() {
        return everyone;
    }

    /** Everyone in the owner's FTB team may edit it. */
    public boolean team() {
        return team;
    }

    public void rename(String value) {
        name = value;
        touch();
    }

    public void color(DyeColor value) {
        color = value;
        touch();
    }

    public void everyone(boolean value) {
        everyone = value;
        touch();
    }

    public void team(boolean value) {
        team = value;
        touch();
    }

    /** After a change of the members or links. */
    public void touch() {
        revision++;
    }

    /** Goes up on every change except those of the graph, which counts its own. Not saved. */
    public int revision() {
        return revision;
    }
}
