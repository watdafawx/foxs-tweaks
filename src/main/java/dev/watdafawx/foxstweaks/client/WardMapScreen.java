package dev.watdafawx.foxstweaks.client;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

import dev.watdafawx.foxstweaks.client.compat.FtbWardTerrain;
import dev.watdafawx.foxstweaks.spawnward.WardChunks;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitEditBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.ModList;
import org.lwjgl.glfw.GLFW;

/** Editing stays local until Use area returns to the owning screen and Apply sends its draft. */
public final class WardMapScreen extends Screen {
    private static final int TOP = 32, SIDE = 146, GOLD = 0xffffce51;
    private static final boolean FTB = ModList.get().isLoaded("ftbchunks");
    private final SpawnWardScreen.Draft draft;
    private final GuiKitTheme theme;
    private final BlockPos pos;
    private final int range;
    private final Map<Long, Integer> terrain = new HashMap<>();
    private record Area(int x0, int x1, int z0, int z1, WardChunks chunks) {
        int count() {
            return chunks == null ? ((x1 >> 4) - (x0 >> 4) + 1) * ((z1 >> 4) - (z0 >> 4) + 1) : chunks.count();
        }
    }
    private final ArrayDeque<Area> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private static final Area EMPTY = new Area(0,-1,0,-1,null);
    private Area area, drag;
    private double cx, cz, zoom;
    private int right, bottom, startX, startZ, lastX, lastZ, operation;
    private boolean others, panning, selecting, clipped;
    private long lastClick;
    private KitButton use, back, forward, nearby;
    private final KitButton[] tools = new KitButton[3];
    private int tool;
    private KitEditBox low, high;
    private String minY, maxY;

    WardMapScreen(SpawnWardScreen.Draft draft, GuiKitTheme theme) {
        super(label("map"));
        this.draft = draft;
        this.theme = theme;
        pos = draft.start.pos();
        range = draft.start.maxRange();
        int[] b = draft.box();
        area = new Area(b[0], b[1], b[4], b[5], draft.chunks);
        minY = draft.y1;
        maxY = draft.y2;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("screen.foxstweaks.spawn_ward." + key, args);
    }

    private KitButton button(int x, int y, int w, String key, Runnable action) {
        return addRenderableWidget(new KitButton(() -> theme, x, y, w, 18, label(key), b -> action.run()));
    }

    private KitEditBox heightField(int x, int y, String value, boolean first) {
        KitEditBox field = new KitEditBox(() -> theme, font, x, y, 43, 16);
        field.setFilter(s -> s.matches("-?\\d{0,6}"));
        field.setValue(value);
        field.setResponder(s -> { if (first) minY = s; else maxY = s; });
        return addRenderableWidget(field);
    }

    @Override protected void init() {
        right = width - SIDE;
        bottom = height - 32;
        int x = right + 7;
        button(8, 7, 20, "minus", () -> zoom(right / 2., (bottom + TOP) / 2., -1));
        button(30, 7, 20, "plus", () -> zoom(right / 2., (bottom + TOP) / 2., 1));
        button(54, 7, 52, "fit", this::fit);
        button(109, 7, 64, "recenter", () -> { cx = pos.getX()+.5; cz = pos.getZ()+.5; });
        nearby = button(176, 7, 82, "nearby", () -> others = !others);
        if (right >= 431) {
            for (int i = 0; i < tools.length; i++) {
                int mode = i;
                tools[i] = button(266 + 54*i, 7, 52, switch (i) {
                    case 0 -> "draw";
                    case 1 -> "append";
                    default -> "erase";
                }, () -> tool = mode);
            }
        } else tool = 0;
        back = button(x, 32, 64, "undo", () -> history(undo, redo));
        forward = button(x+67, 32, 64, "redo", () -> history(redo, undo));
        button(x, 53, 131, "all", () -> change(rectangle(pos.getX()-range, pos.getZ()-range, pos.getX()+range, pos.getZ()+range, 0)));
        button(x, 74, 131, "expand", this::expand);
        button(x, 95, 131, "clear", () -> change(EMPTY));
        low = heightField(x, 130, minY, true);
        high = heightField(x+46, 130, maxY, false);
        button(x+92, 129, 39, "full_height", () -> {
            low.setValue(Integer.toString(draft.start.worldMinY()));
            high.setValue(Integer.toString(draft.start.worldMaxY()));
        });
        button(x, height-25, 55, "cancel", this::onClose);
        use = button(x+58, height-25, 73, "use", this::accept);
        if (zoom == 0) fit();
        SpawnWardOutline.requestNow();
    }

    private void accept() {
        if (area == EMPTY || !validHeight()) return;
        draft.ax = Integer.toString(area.x0);
        draft.bx = Integer.toString(area.x1);
        draft.az = Integer.toString(area.z0);
        draft.bz = Integer.toString(area.z1);
        draft.y1 = minY;
        draft.y2 = maxY;
        draft.chunks = area.chunks;
        onClose();
    }

    private boolean validHeight() {
        for (String s : new String[]{minY, maxY}) {
            int y = SpawnWardScreen.Draft.parse(s, Integer.MIN_VALUE);
            if (y < draft.start.worldMinY() || y > draft.start.worldMaxY()) return false;
        }
        return true;
    }

    @Override public void onClose() { minecraft.setScreen(new SpawnWardScreen(draft)); }
    @Override public boolean isPauseScreen() { return false; }

    private void change(Area next) {
        if (next == area) return;
        if (undo.size() == 64) undo.removeLast();
        undo.push(area);
        redo.clear();
        area = next;
        back.active = true;
        forward.active = false;
    }

    private void history(ArrayDeque<Area> from, ArrayDeque<Area> to) {
        if (!from.isEmpty()) {
            to.push(area);
            area = from.pop();
            back.active = !undo.isEmpty();
            forward.active = !redo.isEmpty();
            clipped = false;
        }
    }

    private boolean allowed(int x, int z) {
        return x*16 >= pos.getX()-range && x*16+15 <= pos.getX()+range
                && z*16 >= pos.getZ()-range && z*16+15 <= pos.getZ()+range;
    }

    private BitSet cells() {
        if (area.chunks != null) return area.chunks.copy();
        BitSet set = new BitSet();
        if (area != EMPTY)
            for (int z = area.z0 >> 4; z <= area.z1 >> 4; z++)
                for (int x = area.x0 >> 4; x <= area.x1 >> 4; x++)
                    if (allowed(x,z)) set.set(WardChunks.index(pos,x,z));
        return set;
    }

    private Area fromCells(BitSet cells) {
        if (cells.isEmpty()) return EMPTY;
        WardChunks mask = new WardChunks(cells);
        int[] b = mask.bounds(pos, range);
        return new Area(b[0],b[1],b[2],b[3],mask);
    }

    private Area rectangle(int ax, int az, int bx, int bz, int op) {
        int x0 = Math.min(ax,bx) >> 4, x1 = Math.max(ax,bx) >> 4;
        int z0 = Math.min(az,bz) >> 4, z1 = Math.max(az,bz) >> 4;
        clipped = !allowed(x0,z0) || !allowed(x1,z1);
        BitSet set = op == 0 ? new BitSet() : cells();
        boolean any = false;
        for (int z = Math.max(z0,(pos.getZ()-range)>>4); z <= Math.min(z1,(pos.getZ()+range)>>4); z++) {
            for (int x = Math.max(x0,(pos.getX()-range)>>4); x <= Math.min(x1,(pos.getX()+range)>>4); x++) {
                if (!allowed(x,z)) continue;
                any = true;
                int i = WardChunks.index(pos,x,z);
                if (op == 3) set.flip(i);
                else set.set(i, op != 2);
            }
        }
        return any ? fromCells(set) : area;
    }

    private void expand() {
        if (area == EMPTY) return;
        BitSet before = cells(), after = (BitSet) before.clone();
        clipped = false;
        for (int i = before.nextSetBit(0); i >= 0; i = before.nextSetBit(i+1)) {
            int x = WardChunks.x(pos,i), z = WardChunks.z(pos,i);
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    if (allowed(x+dx,z+dz)) after.set(WardChunks.index(pos,x+dx,z+dz));
                    else clipped = true;
        }
        change(fromCells(after));
    }

    private void fit() {
        cx = area == EMPTY ? pos.getX()+.5 : (area.x0+area.x1+1)*.5;
        cz = area == EMPTY ? pos.getZ()+.5 : (area.z0+area.z1+1)*.5;
        zoom = Mth.clamp(Math.min((right-32.)/Math.max(64,area.x1-area.x0+1),
                (bottom-TOP-32.)/Math.max(64,area.z1-area.z0+1)), .025, 8);
    }

    /** In-game tests send actual mouse events to these block centres. */
    public int mapX(int x) { return sx(x); }
    public int mapZ(int z) { return sz(z); }
    public int selectedCount() { return area.count(); }

    private int sx(int x) { return (int)Math.round(right*.5+(x-cx)*zoom); }
    private int sz(int z) { return (int)Math.round((bottom+TOP)*.5+(z-cz)*zoom); }
    private double wx(double x) { return cx+(x-right*.5)/zoom; }
    private double wz(double y) { return cz+(y-(bottom+TOP)*.5)/zoom; }
    private boolean inMap(double x, double y) { return x >= 7 && x < right && y >= TOP && y < bottom; }
    private void zoom(double x, double y, double delta) {
        double a = wx(x), b = wz(y);
        zoom = Mth.clamp(zoom*Math.pow(1.25,delta), .025, 8);
        cx += a-wx(x);
        cz += b-wz(y);
        constrain();
    }
    private void constrain() {
        cx = Mth.clamp(cx,pos.getX()-range,pos.getX()+range+1);
        cz = Mth.clamp(cz,pos.getZ()-range,pos.getZ()+range+1);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (!inMap(x,y)) return super.mouseScrolled(x,y,dx,dy);
        if (!selecting) zoom(x,y,dy);
        return true;
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if (!inMap(x,y)) {
            lastClick = 0;
            return super.mouseClicked(x,y,button);
        }
        setFocused(null);
        if (button == 1 || button == 2) { panning = true; return true; }
        if (button != 0) return false;
        startX = Mth.floor(wx(x));
        startZ = Mth.floor(wz(y));
        long time = net.minecraft.Util.getMillis();
        boolean twice = time-lastClick < 300 && lastX == startX>>4 && lastZ == startZ>>4;
        lastX = startX>>4;
        lastZ = startZ>>4;
        lastClick = time;
        operation = hasControlDown() ? 2 : hasShiftDown() ? 1 : twice && tool == 0 ? 3 : tool;
        if (operation == 3 && allowed(lastX,lastZ) && !undo.isEmpty()) history(undo,redo);
        selecting = true;
        drag = rectangle(startX,startZ,startX,startZ,operation);
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (panning) { cx -= dx/zoom; cz -= dy/zoom; constrain(); return true; }
        if (selecting) {
            drag = rectangle(startX,startZ,Mth.floor(wx(x)),Mth.floor(wz(y)),operation);
            return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (panning) { panning = false; return true; }
        if (selecting) {
            selecting = false;
            int bx = Mth.floor(wx(x)), bz = Mth.floor(wz(y));
            if ((bx>>4) != lastX || (bz>>4) != lastZ || operation != 0) lastClick = 0;
            change(rectangle(startX,startZ,bx,bz,operation));
            return true;
        }
        return super.mouseReleased(x,y,button);
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (!(getFocused() instanceof KitEditBox) && hasControlDown()) {
            if (key == GLFW.GLFW_KEY_Z && !hasShiftDown()) { history(undo,redo); return true; }
            if (key == GLFW.GLFW_KEY_Y || key == GLFW.GLFW_KEY_Z) { history(redo,undo); return true; }
        }
        return super.keyPressed(key,scan,mods);
    }


    private int surface(int x, int z) {
        var chunk = minecraft.level.getChunkSource().getChunkNow(x,z);
        if (chunk == null) return 0;
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8);
        var p = new BlockPos(x*16+8, y, z*16+8);
        int rgb = chunk.getBlockState(p).getMapColor(minecraft.level,p).col;
        return rgb == 0 ? 0 : 0xff000000 | (rgb & 0xfefefe) >> 1;
    }

    private boolean terrain(GuiGraphics g, int x0, int z0, int x1, int z1) {
        boolean found = false;
        for (int rz = z0 >> 5; rz <= z1 >> 5; rz++) {
            for (int rx = x0 >> 5; rx <= x1 >> 5; rx++) {
                int x = sx(rx*512), y = sz(rz*512);
                if (FTB && FtbWardTerrain.draw(g,rx,rz,x,y,sx(rx*512+512)-x,sz(rz*512+512)-y)) {
                    found = true;
                    continue;
                }
                int dist = minecraft.options.getEffectiveRenderDistance()+2;
                int px = minecraft.player.getBlockX()>>4, pz = minecraft.player.getBlockZ()>>4;
                for (int a = Math.max(Math.max(rx*32,x0),px-dist); a <= Math.min(Math.min(rx*32+31,x1),px+dist); a++)
                    for (int b = Math.max(Math.max(rz*32,z0),pz-dist); b <= Math.min(Math.min(rz*32+31,z1),pz+dist); b++) {
                        long key = ChunkPos.asLong(a,b);
                        Integer col = terrain.get(key);
                        if (col == null) {
                            col = surface(a,b);
                            if (col != 0) terrain.put(key,col);
                        }
                        if (col != 0) g.fill(sx(a*16),sz(b*16),sx(a*16+16),sz(b*16+16),col);
                    }
            }
        }
        return found;
    }

    private record View(int x, int y, double cx, double cz, double scale) {
        int u(int a) { return x+(int)Math.round((a-cx)*scale); }
        int v(int b) { return y+(int)Math.round((b-cz)*scale); }

        void paint(GuiGraphics g, BlockPos pos, Area a, int rgb, int opacity) {
            if (a == EMPTY) return;
            int fill = opacity << 24 | rgb, line = 0xff000000 | rgb;
            if (a.chunks == null) {
                int l = u(a.x0), t = v(a.z0), r = Math.max(l+1,u(a.x1+1)), b = Math.max(t+1,v(a.z1+1));
                g.fill(l,t,r,b,fill);
                g.renderOutline(l,t,r-l,b-t,line);
                return;
            }
            var cells = a.chunks;
            for (int i = cells.next(0); i >= 0; ) {
                int x = WardChunks.x(pos,i), z = WardChunks.z(pos,i), end = x;
                while (cells.has(pos,end+1,z)) end++;
                int l = u(x*16), r = Math.max(l+1,u(end*16+16)), t = v(z*16), b = Math.max(t+1,v(z*16+16));
                g.fill(l,t,r,b,fill);
                g.fill(l,t,l+1,b,line);
                g.fill(r-1,t,r,b,line);
                for (int j = x; j <= end; j++) {
                    if (!cells.has(pos,j,z-1)) g.fill(u(j*16),t,u(j*16+16),t+1,line);
                    if (!cells.has(pos,j,z+1)) g.fill(u(j*16),b-1,u(j*16+16),b,line);
                }
                i = cells.next(i+end-x+1);
            }
        }

        void markers(GuiGraphics g, BlockPos pos) {
            int x = u(pos.getX()), z = v(pos.getZ());
            g.fill(x-3,z-3,x+4,z+4,0xff201809);
            g.fill(x-2,z-2,x+3,z+3,GOLD);
            var p = Minecraft.getInstance().player;
            if (p != null) {
                int a = u(p.getBlockX()), b = v(p.getBlockZ());
                g.renderOutline(a-3,b-3,7,7,0xffffffff);
            }
        }
    }

    /** The ground under the small map, read from the loaded chunks: the only terrain without FTB Chunks, and what fills its unexplored tiles. */
    private static final class Ground {
        /** Chunks load while the screen is open, so the colours are read again this often. */
        private static final long KEEP_MS = 2000;

        private static net.minecraft.client.multiplayer.ClientLevel level;
        private static BlockPos at;
        private static int span, cells;
        private static long readAt;
        private static int[] colours = {};

        static void draw(GuiGraphics g, View view, BlockPos pos, int size, int newSpan) {
            var now = Minecraft.getInstance().level;
            if (now == null) return;
            int step = Math.max(1,newSpan/16);
            // The map shows a little more than the span on each side.
            int half = (int)Math.ceil(size/2./view.scale/step)+1;
            int x0 = (Math.floorDiv(pos.getX(),step)-half)*step, z0 = (Math.floorDiv(pos.getZ(),step)-half)*step;
            long time = net.minecraft.Util.getMillis();
            if (level != now || !pos.equals(at) || span != newSpan || cells != half*2+1 || time-readAt > KEEP_MS) {
                level = now; at = pos.immutable(); span = newSpan; cells = half*2+1; readAt = time;
                read(x0,z0,step);
            }
            for (int j = 0; j < cells; j++)
                for (int i = 0; i < cells; i++) {
                    int c = colours[j*cells+i];
                    if (c != 0) g.fill(view.u(x0+i*step),view.v(z0+j*step),view.u(x0+(i+1)*step),view.v(z0+(j+1)*step),c);
                }
        }

        private static void read(int x0, int z0, int step) {
            colours = new int[cells*cells];
            var p = new BlockPos.MutableBlockPos();
            for (int i = 0; i < cells; i++) {
                int north = Integer.MIN_VALUE;
                for (int j = 0; j < cells; j++) {
                    int x = x0+i*step, z = z0+j*step;
                    var chunk = level.getChunkSource().getChunkNow(x>>4,z>>4);
                    if (chunk == null) { north = Integer.MIN_VALUE; continue; }
                    int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15), rgb = 0;
                    // Glass and the like have no map colour: show what is under them.
                    for (int b = y; b > y-8 && b >= level.getMinBuildHeight() && rgb == 0; b--)
                        rgb = chunk.getBlockState(p.set(x,b,z)).getMapColor(level,p).col;
                    // Shaded against the ground to the north like a vanilla map, and darkened so the box and grid stay readable.
                    int shade = north == Integer.MIN_VALUE || y == north ? 66 : y > north ? 78 : 54;
                    north = y;
                    if (rgb != 0)
                        colours[j*cells+i] = 0xff000000 | (rgb>>16&255)*shade/100<<16 | (rgb>>8&255)*shade/100<<8 | (rgb&255)*shade/100;
                }
            }
        }
    }

    /** Dev checks: how much of the small map shows ground, 0 to 1. */
    public static float devGround() {
        return Ground.colours.length == 0 ? 0 : (float)java.util.Arrays.stream(Ground.colours).filter(c -> c != 0).count()/Ground.colours.length;
    }

    static void preview(GuiGraphics g, Font font, SpawnWardScreen.Draft d, int x,int y,int size,int[] b) {
        BlockPos p = d.start.pos();
        int reach = Math.max(Math.max(p.getX()-b[0],b[1]-p.getX()),Math.max(p.getZ()-b[4],b[5]-p.getZ()));
        int span = 32;
        while (span < reach) span *= 2;
        double scale = (size-12.)/(2*span+1);
        View view = new View(x+size/2,y+size/2,p.getX()+.5,p.getZ()+.5,scale);
        g.enableScissor(x,y,x+size,y+size);
        Ground.draw(g,view,p,size,span);
        if (FTB) {
            for (int a = (p.getX()-span)>>9; a <= (p.getX()+span)>>9; a++)
                for (int c = (p.getZ()-span)>>9; c <= (p.getZ()+span)>>9; c++) {
                    int l = view.u(a*512), t = view.v(c*512);
                    FtbWardTerrain.draw(g,a,c,l,t,view.u(a*512+512)-l,view.v(c*512+512)-t);
                }
        }
        int step = Math.max(16,span/4);
        for (int i = -5; i <= 5; i++) {
            int u = view.u(Math.floorDiv(p.getX(),step)*step+i*step);
            int v = view.v(Math.floorDiv(p.getZ(),step)*step+i*step);
            g.fill(u,y,u+1,y+size,0x44829cb8);
            g.fill(x,v,x+size,v+1,0x44829cb8);
        }
        view.paint(g,p,new Area(b[0],b[1],b[4],b[5],d.chunks),SpawnWardScreen.boxRgb(d.start.rain(),d.mega,d.dread),76);
        if (d.chunks == null) {
            int a = view.u(d.clampXZ(SpawnWardScreen.Draft.parse(d.ax,b[0]),p.getX()));
            int c = view.v(d.clampXZ(SpawnWardScreen.Draft.parse(d.az,b[4]),p.getZ()));
            int e = view.u(d.clampXZ(SpawnWardScreen.Draft.parse(d.bx,b[1]),p.getX()));
            int f = view.v(d.clampXZ(SpawnWardScreen.Draft.parse(d.bz,b[5]),p.getZ()));
            g.fill(a-2,c-2,a+3,c+3,0xff61dbff);
            g.fill(e-2,f-2,e+3,f+3,0xffffa580);
        }
        view.markers(g,p);
        String s = "±" + span;
        g.fill(x,y+size-10,x+font.width(s)+4,y+size,0xdd101722);
        g.drawString(font,s,x+2,y+size-9,0xffeeeeee,false);
        g.disableScissor();
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {
        theme.drawPanel(g,0,0,width,height);
        theme.drawInsetFrame(g,5,TOP-2,right-3,bottom-TOP+4,0xff151d28);
        g.enableScissor(7,TOP,right,bottom);
        int x0 = Mth.floor(wx(7))>>4, x1 = Mth.floor(wx(right))>>4;
        int z0 = Mth.floor(wz(TOP))>>4, z1 = Mth.floor(wz(bottom))>>4;
        int radius = range/16+3, px = pos.getX()>>4, pz = pos.getZ()>>4;
        boolean ftb = terrain(g,Math.max(x0,px-radius),Math.max(z0,pz-radius),Math.min(x1,px+radius),Math.min(z1,pz+radius));
        int step = 1;
        while (step*16*zoom < 6) step *= 2;
        for (int x = Math.floorDiv(x0,step)*step; x <= x1; x += step)
            g.fill(sx(x*16),TOP,sx(x*16)+1,bottom,0x558293a7);
        for (int z = Math.floorDiv(z0,step)*step; z <= z1; z += step)
            g.fill(7,sz(z*16),right,sz(z*16)+1,0x558293a7);
        int left = sx(pos.getX()-range), edge = sx(pos.getX()+range+1);
        int top = sz(pos.getZ()-range), end = sz(pos.getZ()+range+1);
        for (int i = left; i < edge; i+=8) {
            g.fill(i,top,i+4,top+1,GOLD);
            g.fill(i,end,i+4,end+1,GOLD);
        }
        for (int i = top; i < end; i+=8) {
            g.fill(left,i,left+1,i+4,GOLD);
            g.fill(edge,i,edge+1,i+4,GOLD);
        }
        View view = new View(right/2,(bottom+TOP)/2,cx,cz,zoom);
        if (others) for (var b : SpawnWardOutline.nearby()) {
            if (b.pos().equals(pos)) continue;
            view.paint(g,b.pos(),new Area(b.minX(),b.maxX(),b.minZ(),b.maxZ(),b.chunks()),0xc0b1ff,36);
        }
        Area a = selecting ? drag : area;
        int rgb = SpawnWardScreen.boxRgb(draft.start.rain(),draft.mega,draft.dread);
        view.paint(g,pos,a,rgb,82);
        int x = Mth.floor(wx(mx))>>4, z = Mth.floor(wz(my))>>4;
        if (inMap(mx,my))
            g.renderOutline(sx(x*16),sz(z*16),Math.max(1,sx(x*16+16)-sx(x*16)),Math.max(1,sz(z*16+16)-sz(z*16)),allowed(x,z)?0xffffffff:0xffff6655);
        view.markers(g,pos);
        String legend = (ftb ? "FTB Chunks" : label("local").getString()) + "   /   " + (step*16) + " blocks";
        g.fill(10,TOP+3,16+font.width(legend),TOP+16,0xd0151d28);
        g.drawString(font,legend,13,TOP+6,0xffffffff,false);
        g.fill(right-17,TOP+3,right-3,TOP+16,0xd0151d28);
        g.drawString(font,"N",right-13,TOP+6,0xffffffff,false);
        g.disableScissor();
        back.active = !undo.isEmpty();
        forward.active = !redo.isEmpty();
        nearby.setSelected(others);
        for (int i = 0; i < tools.length; i++)
            if (tools[i] != null) tools[i].setSelected(tool == i);
        use.active = area != EMPTY && validHeight();
        int tx = right+8;
        if (tx >= 264) g.drawString(font,title,tx,12,theme.text,false);
        g.drawString(font,label("y"),tx,119,validHeight()?theme.muted:theme.error,false);
        g.drawString(font,label("count",a.count()),tx,156,theme.text,false);
        if (a != EMPTY) {
            g.drawString(font,(a.x1-a.x0+1)+" × "+(a.z1-a.z0+1)+" blocks",tx,168,theme.muted,false);
            g.drawString(font,"X  "+a.x0+" … "+a.x1,tx,180,theme.muted,false);
            g.drawString(font,"Z  "+a.z0+" … "+a.z1,tx,192,theme.muted,false);
        }
        if (height >= 260) {
            g.drawString(font,label("ward_key"),tx,210,theme.text,false);
            g.fill(tx,211,tx+6,217,GOLD);
            g.drawString(font,label("player_key"),tx,222,theme.text,false);
            g.renderOutline(tx,223,6,6,theme.text);
        }
        if (height >= 318) {
            g.drawString(font,label(tool == 1 ? "add_active" : tool == 2 ? "remove_active" : "replace"),tx,242,theme.muted,false);
            g.drawString(font,label("add"),tx,254,theme.muted,false);
            g.drawString(font,label("subtract"),tx,266,theme.muted,false);
            g.drawString(font,label("toggle"),tx,278,theme.muted,false);
        }
        String line = inMap(mx,my) ? "X "+Mth.floor(wx(mx))+"   Z "+Mth.floor(wz(my))+"    Chunk "+x+", "+z : label("pan").getString();
        GuiKitTheme.drawClippedText(g,font,Component.literal(line),9,right,bottom+6,theme.text,false);
        GuiKitTheme.drawClippedText(g,font,label(clipped ? "clipped" : "instructions"),9,right,bottom+17,clipped?theme.error:theme.muted,false);
    }
}
