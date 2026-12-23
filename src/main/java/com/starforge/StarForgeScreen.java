package com.starforge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

public class StarForgeScreen extends AbstractContainerScreen<StarForgeMenu> {
    private static final int BAR_X = 84, BAR_Y = 44, BAR_W = 84;

    private static final int EDGE = 0xFF0B0C14;
    private static final int SLOT_BG = 0xFF0F1019;
    private static final int SLOT_SHADOW = 0xFF05060A;
    private static final int SLOT_LIGHT = 0xFF3F4468;

    private static final int[] HINT_COLORS = {0xFF5CE08A, 0xFFFFA64D, 0xFF8C9BFF, 0xFFFFE066};
    private static final String[] HINT_LETTERS = {"E", "C", "M", "S"};
    private static final int[] REACTOR = {0x5AD8FF, 0xFFB84A, 0xD85AFF};   // tier colours

    private static final String[] HINT_NAMES =
            {"Efficiency Upgrade", "Capacity Upgrade", "Multi-Item Upgrade", "Speed Upgrade"};

    public StarForgeScreen(StarForgeMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 176;
        imageHeight = 210;
        inventoryLabelY = 119;
    }

    private static int mix(int c1, int c2, float t) {
        int r = (int) (((c1 >> 16) & 255) * (1 - t) + ((c2 >> 16) & 255) * t);
        int g = (int) (((c1 >> 8) & 255) * (1 - t) + ((c2 >> 8) & 255) * t);
        int b = (int) ((c1 & 255) * (1 - t) + (c2 & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static String fmt(long n) {
        if (n >= 1_000_000_000L) return String.format(Locale.ROOT, "%.1fB", n / 1e9);
        if (n >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", n / 1e6);
        if (n >= 10_000L) return String.format(Locale.ROOT, "%.1fK", n / 1e3);
        return Long.toString(n);
    }

    private long usePerSecond() {
        return menu.costPerCycle() * 20L / menu.cycleTicks();
    }

    private boolean hasRecipe() {
        for (int i = 0; i < menu.activeFilterSlots(); i++)
            if (menu.slots.get(i).hasItem()) return true;
        return false;
    }

    private void drawSlot(GuiGraphics g, int x, int y) {
        g.fill(x - 1, y - 1, x + 17, y + 17, SLOT_LIGHT);
        g.fill(x - 1, y - 1, x + 16, y + 16, SLOT_SHADOW);
        g.fill(x, y, x + 16, y + 16, SLOT_BG);
    }

    private void drawLock(GuiGraphics g, int x, int y) {
        int c = 0xFF6A6E8C;
        g.fill(x + 5, y + 3, x + 6, y + 8, c);
        g.fill(x + 10, y + 3, x + 11, y + 8, c);
        g.fill(x + 5, y + 3, x + 11, y + 4, c);
        g.fill(x + 4, y + 7, x + 12, y + 13, c);
        g.fill(x + 7, y + 9, x + 9, y + 11, 0xFF1B1D2A);
    }

    private void small(GuiGraphics g, String s, int x, int y, int color, boolean right) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75f, 0.75f, 1f);
        g.drawString(font, s, right ? -font.width(s) : 0, 0, color, false);
        g.pose().popPose();
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        long t = Util.getMillis();
        boolean working = menu.isWorking();
        float pulse = 0.5f + 0.5f * (float) Math.sin(t / 250.0);

        drawReactor(g, leftPos + imageWidth + 3, topPos, 74, 128, t, working, partial);
        int x0 = leftPos, y0 = topPos, x1 = x0 + imageWidth, y1 = y0 + imageHeight;
        int accent = working ? mix(0xFF3A4180, 0xFF8FA0FF, pulse) : 0xFF3A4180;

        g.fill(x0, y0, x1, y1, EDGE);
        g.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, accent);
        g.fillGradient(x0 + 2, y0 + 2, x1 - 2, y1 - 2, 0xFF262A3F, 0xFF161824);

        if (working) {   // twinkling star field drifting across the panel
            for (int i = 0; i < 30; i++) {
                int sx = (int) ((i * 53 + t / (35 + (i % 5) * 18)) % (imageWidth - 6)) + 3;
                int sy = (i * 29) % (imageHeight - 6) + 3;
                int a = (int) (50 + 70 * Math.sin(t / 280.0 + i * 1.7));
                g.fill(x0 + sx, y0 + sy, x0 + sx + 1, y0 + sy + 1, (a << 24) | 0x9FB0FF);
            }
        }

        for (Slot s : menu.slots) drawSlot(g, x0 + s.x, y0 + s.y);

        // AE2 link light
        int ls = menu.linkStatus();
        if (ls > 0) {
            int dot = ls == 2 ? mix(0xFF2FA862, 0xFF7CFFB0, pulse) : ls == 3 ? 0xFFE0A030 : 0xFFB02A3A;
            g.fill(x0 + 141, y0 + 7, x0 + 146, y0 + 12, EDGE);
            g.fill(x0 + 142, y0 + 8, x0 + 145, y0 + 11, dot);
        }

        for (int i = 0; i < 4; i++) {
            Slot s = menu.slots.get(StarForgeMenu.UPG_START + i);
            if (!s.hasItem())
                g.drawString(font, HINT_LETTERS[i], x0 + s.x + 5, y0 + s.y + 4,
                        mix(HINT_COLORS[i], 0xFF0F1019, 0.55f), false);
        }

        for (int i = menu.activeFilterSlots(); i < 9; i++) {
            Slot s = menu.slots.get(i);
            g.fill(x0 + s.x, y0 + s.y, x0 + s.x + 16, y0 + s.y + 16, 0xDD0A0B12);
            drawLock(g, x0 + s.x, y0 + s.y);
        }

        int x = x0 + BAR_X, y = y0 + BAR_Y;
        g.fill(x - 1, y - 1, x + BAR_W + 1, y + 7, SLOT_SHADOW);
        g.fill(x, y, x + BAR_W, y + 6, SLOT_BG);
        int fw = (int) (BAR_W * menu.energyFraction());
        if (fw > 0) g.fillGradient(x, y, x + fw, y + 6, 0xFFFF6B6B, 0xFFB02A3A);
        for (int i = 8; i < BAR_W; i += 8) g.fill(x + i, y, x + i + 1, y + 6, 0x55000000);
        for (int sx = 0; sx < fw; sx++)   // flowing stripes
            if (((sx + t / 45) % 9) < 2) g.fill(x + sx, y, x + sx + 1, y + 6, 0x22FFFFFF);

        int py = y + 10;
        g.fill(x - 1, py - 1, x + BAR_W + 1, py + 7, SLOT_SHADOW);
        g.fill(x, py, x + BAR_W, py + 6, SLOT_BG);
        if (hasRecipe()) {
            int w = (int) (BAR_W * menu.progressFraction());
            if (w > 0) g.fillGradient(x, py, x + w, py + 6, 0xFF5CF0A0, 0xFF1FA862);
            if (working) {
                int shine = (int) ((t / 15) % BAR_W);
                if (shine < w) g.fill(x + shine, py, x + Math.min(shine + 6, w), py + 6, 0x66FFFFFF);
                if (w > 1) g.fill(x + w - 2, py - 1, x + w, py + 7, 0xCCFFFFFF);
            }
        }

        if (working) {
            int color = ((int) (80 + 150 * pulse) << 24) | 0x55FF99;
            for (int i = 0; i < menu.activeFilterSlots(); i++) {
                Slot s = menu.slots.get(i);
                if (s.hasItem()) g.renderOutline(x0 + s.x - 1, y0 + s.y - 1, 18, 18, color);
            }
        }

        for (int i = 0; i < 9; i++) {
            long c = menu.bufferCount(i);
            if (c <= 0) continue;
            Slot s = menu.slots.get(StarForgeMenu.OUT_START + i);
            String txt = fmt(c);
            g.pose().pushPose();
            g.pose().translate(x0 + s.x + 8, y0 + s.y + 19, 0);
            g.pose().scale(0.6f, 0.6f, 1f);
            g.drawString(font, txt, -font.width(txt) / 2, 0, 0xFFE8EAFF, false);
            g.pose().popPose();
        }
    }

    // ------------------------------------------------------------------ reactor display
    private static float ss(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x * x * (3f - 2f * x);
    }

    private void fillCircle(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int w = (int) Math.sqrt(r * r - dy * dy);
            g.fill(cx - w, cy + dy, cx + w + 1, cy + dy + 1, color);
        }
    }

    private void smallCentered(GuiGraphics g, String str, int cx, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(0.65f, 0.65f, 1f);
        g.drawString(font, str, -font.width(str) / 2, 0, color, false);
        g.pose().popPose();
    }

    /**
     * A live view of the machine's core. It mirrors the real machine: the boot progress comes from the
     * block entity, so closing and reopening the GUI never resets it.
     */
    private void drawReactor(GuiGraphics g, int vx, int vy, int vw, int vh, long t, boolean working, float partial) {
        int rgb = REACTOR[Math.min(2, menu.tierIndex())];
        float a = menu.bootProgress(partial);
        float spin = menu.spin(partial);
        float pulse = 0.5f + 0.5f * (float) Math.sin(t / 260.0);
        float flash = (float) Math.exp(-Math.pow((a - 0.40f) / 0.05f, 2));       // core ignition
        float launch = (float) Math.exp(-Math.pow((a - 0.52f) / 0.04f, 2));      // beam launch
        int cx = vx + vw / 2, cy = vy + 56;

        // frame + background (the border flares at ignition and launch)
        float edge = Math.min(1f, a * (0.55f + 0.45f * pulse) + flash * 0.6f + launch * 0.6f);
        g.fill(vx, vy, vx + vw, vy + vh, EDGE);
        g.fill(vx + 1, vy + 1, vx + vw - 1, vy + vh - 1, mix(0xFF3A4180, 0xFF000000 | rgb, edge));
        g.fillGradient(vx + 2, vy + 2, vx + vw - 2, vy + vh - 2, 0xFF10121C, 0xFF05060B);
        for (int ly = vy + 3; ly < vy + vh - 3; ly += 3)                       // scan lines
            g.fill(vx + 2, ly, vx + vw - 2, ly + 1, 0x0CFFFFFF);
        int band = (int) ((t / 25) % (vh - 8));                                  // moving scan band
        g.fill(vx + 2, vy + 3 + band, vx + vw - 2, vy + 5 + band, 0x16000000 | rgb);

        // power lines drawing inward while charging (first part of the boot)
        float charge = ss(1f - Math.abs(a - 0.12f) / 0.14f);
        if (charge > 0f) {
            for (int k = 0; k < 4; k++) {
                int lx = vx + 6 + k * 21;
                int py = vy + 3 + (int) ((t / 9 + k * 31) % (vh - 8));
                g.fill(lx, py, lx + 1, py + 6, ((int) (0xAA * charge) << 24) | rgb);
            }
        }

        // energy beam rising from the core
        float bp = ss((a - 0.50f) / 0.32f);
        if (bp > 0f) {
            int top = cy - (int) ((cy - vy - 26) * bp);
            g.fill(cx - 5, top, cx + 5, cy, 0x16000000 | rgb);
            g.fill(cx - 3, top, cx + 3, cy, 0x26000000 | rgb);
            g.fill(cx - 1, top, cx + 1, cy, 0xAA000000 | rgb);
            int span = Math.max(1, cy - vy - 26);
            for (int k = 0; k < 4; k++) {                                        // pulses climbing the beam
                int py = cy - (int) ((t / 12 + k * 19) % span);
                if (py >= top) g.fill(cx - 4, py, cx + 4, py + 1, 0x88000000 | rgb);
            }
            if (bp < 0.99f) g.fill(cx - 6, top - 1, cx + 6, top + 1, 0xFFFFFFFF); // bright tip while climbing
        }

        // the Rift at the top of the beam: opens when the beam arrives, bigger with a higher Rift level
        float ro = ss((a - 0.78f) / 0.22f);
        if (ro > 0f) {
            int lvl = menu.riftLevel();
            int ry = (int) ((5 + lvl * 2.2f) * ro), rx = Math.max(2, (int) ((2.5f + lvl * 1.3f) * ro));
            int ryc = vy + 20;
            for (int dy = -ry - 3; dy <= ry + 3; dy++) {                          // soft glow
                float f = 1f - (float) (dy * dy) / ((ry + 3) * (ry + 3));
                if (f <= 0f) continue;
                int w = (int) ((rx + 4) * Math.sqrt(f));
                g.fill(cx - w, ryc + dy, cx + w + 1, ryc + dy + 1, ((int) (0x26 * ro) << 24) | rgb);
            }
            for (int dy = -ry; dy <= ry; dy++) {                                  // the dark tear with a bright rim
                float f = 1f - (float) (dy * dy) / (float) (ry * ry);
                if (f < 0f) continue;
                int w = (int) (rx * Math.sqrt(f));
                g.fill(cx - w, ryc + dy, cx + w + 1, ryc + dy + 1, 0xFF05040A);
                g.fill(cx - w, ryc + dy, cx - w + 1, ryc + dy + 1, 0xFF000000 | rgb);
                g.fill(cx + w, ryc + dy, cx + w + 1, ryc + dy + 1, 0xFF000000 | rgb);
            }
            for (int k = 0; k < 5; k++) {                                         // stars swirling inside
                double ang = t * 0.002 * (1 + k * 0.3) + k * 1.3;
                int sx = cx + (int) (Math.cos(ang) * rx * 0.6), sy = ryc + (int) (Math.sin(ang) * ry * 0.7);
                g.fill(sx, sy, sx + 1, sy + 1, 0xCCFFFFFF);
            }
        }

        // gyroscope rings (appear one after another while booting), with comet-tailed orbs
        for (int i = 0; i < 3; i++) {
            float ra = ss((a - 0.12f - i * 0.12f) / 0.3f);
            if (ra <= 0f) continue;
            float rr = (15 + i * 6) * ra;
            float tilt = 0.30f + 0.28f * (float) Math.sin(t * 0.0009 + i * 2.1);
            int dir = (i % 2 == 0) ? 1 : -1;
            double base = Math.toRadians(spin * 1.2) * dir * (1 + i * 0.4);
            int pts = 40;
            for (int k = 0; k < pts; k++) {
                double ang = base + k * Math.PI * 2 / pts;
                float depth = (float) Math.sin(ang);
                int px = cx + (int) (rr * Math.cos(ang));
                int py = cy + (int) (rr * depth * tilt);
                int size = depth > 0 ? 2 : 1;
                int alpha = depth > 0 ? 0xDD : 0x66;
                g.fill(px, py, px + size, py + size, (alpha << 24) | rgb);
            }
            double oa = base * 2.3 + i;
            for (int tr = 4; tr >= 0; tr--) {                                    // orb with a fading tail
                double ang = oa - dir * tr * 0.22;
                int ox = cx + (int) (rr * Math.cos(ang)), oy = cy + (int) (rr * Math.sin(ang) * tilt);
                int sz = tr == 0 ? 3 : 2;
                int al = tr == 0 ? 0xFF : 0xB0 - tr * 0x28;
                g.fill(ox - 1, oy - 1, ox - 1 + sz, oy - 1 + sz, (al << 24) | (tr == 0 ? 0xFFFFFF : rgb));
            }
        }

        // ignition: shockwave ring expanding from the core
        float sw = ss((a - 0.34f) / 0.22f);
        if (sw > 0f && sw < 1f) {
            int pts = 56;
            float srad = 6 + 38 * sw;
            for (int k = 0; k < pts; k++) {
                double ang = k * Math.PI * 2 / pts;
                int px = cx + (int) (srad * Math.cos(ang)), py = cy + (int) (srad * Math.sin(ang) * 0.9);
                g.fill(px, py, px + 2, py + 2, ((int) (0xCC * (1 - sw)) << 24) | rgb);
            }
        }

        // the core: dim when offline, ignites as it boots (with a white flash)
        float cs = ss(a / 0.5f);
        int radius = (int) (3 + 8 * cs + 1.2f * Math.sin(t / 150.0));
        int coreCol = mix(0xFF3A3F55, 0xFF000000 | rgb, ss(a / 0.4f));
        fillCircle(g, cx, cy, radius + 8, ((int) (0x14 * cs) << 24) | rgb);
        fillCircle(g, cx, cy, radius + 4, ((int) (0x2C * cs) << 24) | rgb);
        if (flash > 0.02f) fillCircle(g, cx, cy, radius + 9, ((int) (0x70 * flash) << 24) | 0xFFFFFF);
        fillCircle(g, cx, cy, radius, coreCol);
        fillCircle(g, cx, cy, Math.max(1, radius / 2), mix(0xFF6A6E8C, 0xFFFFFFFF, cs));

        // equaliser bars + status text
        int baseY = vy + vh - 17;
        for (int k = 0; k < 8; k++) {
            int hgt = 2 + (int) (a * 11 * Math.abs(Math.sin(t / 170.0 + k * 0.9)));
            int bx = vx + 7 + k * 8;
            g.fillGradient(bx, baseY - hgt, bx + 5, baseY, 0xFF000000 | rgb, 0xFF222638);
        }
        String status = a <= 0.02f ? "OFFLINE"
                : a >= 0.98f ? "ONLINE"
                : (working ? "BOOTING " : "SHUTDOWN ") + (int) (a * 100) + "%";
        smallCentered(g, status, cx, vy + vh - 12, mix(0xFF9AA0C8, 0xFF000000 | rgb, a));
        smallCentered(g, "REACTOR CORE", cx, vy + 5, 0xFF9AA0C8);
        if (menu.riftPower() > 0) {
            String riftTxt = "RIFT LV " + menu.riftLevel() + "  +" + menu.riftBonusPercent() + "%";
            smallCentered(g, riftTxt, cx, vy + vh - 6, mix(0xFF9AA0C8, 0xFFFFFFFF, 0.4f + 0.3f * pulse));
        } else {
            smallCentered(g, "RIFT DORMANT", cx, vy + vh - 6, 0xFF565A78);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, titleLabelX, titleLabelY, 0xFFE8EAFF, false);
        small(g, "Power: " + fmt(menu.energyStored()) + " / " + fmt(menu.energyCapacity()) + " FE",
                8, 64, 0xFFFF9AA5, false);
        small(g, "Output", 8, 77, 0xFF9AA0C8, false);
        if (menu.linkStatus() > 0) small(g, "ME", 150, 6, menu.linkStatus() == 2 ? 0xFF7CFFB0 : menu.linkStatus() == 3 ? 0xFFE0A030 : 0xFFFF6B6B, false);
        small(g, "Uses " + fmt(usePerSecond()) + " FE/s", 168, 77, 0xFFFF9AA5, true);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF9AA0C8, false);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);

        int x = leftPos + BAR_X, y = topPos + BAR_Y;
        if (menu.linkStatus() > 0 && mx >= leftPos + 140 && mx <= leftPos + 164 && my >= topPos + 5 && my <= topPos + 14) {
            int st = menu.linkStatus();
            g.renderTooltip(font, Component.literal(st == 2
                    ? "AE2: connected - items go straight into your network"
                    : st == 3 ? "AE2: not on a powered network - touch a cable or network block that is powered"
                    : "AE2: starting up..."), mx, my);
        } else if (mx >= x && mx <= x + BAR_W && my >= y && my <= y + 6) {
            g.renderTooltip(font, Component.literal(String.format(Locale.ROOT, "Power: %,d / %,d FE",
                    menu.energyStored(), menu.energyCapacity())), mx, my);
        } else if (mx >= x && mx <= x + BAR_W && my >= y + 10 && my <= y + 16) {
            List<Component> tip = new ArrayList<>();
            tip.add(Component.literal(!hasRecipe() ? "Idle - set a recipe item"
                    : menu.isWorking() ? "Working" : "Waiting for power"));
            tip.add(Component.literal(String.format(Locale.ROOT, "Cycle: %.2f s  |  Cost: %,d FE",
                    menu.cycleTicks() / 20.0, menu.costPerCycle())));
            g.renderComponentTooltip(font, tip, mx, my);
        } else if (hoveredSlot != null && menu.getCarried().isEmpty()) {
            int i = hoveredSlot.index;
            boolean out = i >= StarForgeMenu.OUT_START && i < StarForgeMenu.OUT_END;
            boolean upg = i >= StarForgeMenu.UPG_START && i < StarForgeMenu.UPG_END;
            if (out && hoveredSlot.hasItem()) {
                List<Component> tip = new ArrayList<>(Screen.getTooltipFromItem(minecraft, hoveredSlot.getItem()));
                tip.add(Component.literal("Stored: " + String.format(Locale.ROOT, "%,d",
                        menu.bufferCount(i - StarForgeMenu.OUT_START))));
                g.renderComponentTooltip(font, tip, mx, my);
            } else if (upg && !hoveredSlot.hasItem()) {
                g.renderTooltip(font, Component.literal(HINT_NAMES[i - StarForgeMenu.UPG_START]), mx, my);
            } else if (!hoveredSlot.hasItem() && i < 9 && i >= menu.activeFilterSlots()) {
                g.renderTooltip(font, Component.literal("Locked - add Multi-Item Upgrades"), mx, my);
            } else if (!hoveredSlot.hasItem() && i < 9) {
                g.renderTooltip(font, Component.literal("Click with an item to set the recipe"), mx, my);
            } else {
                renderTooltip(g, mx, my);
            }
        } else {
            renderTooltip(g, mx, my);
        }
    }
}
