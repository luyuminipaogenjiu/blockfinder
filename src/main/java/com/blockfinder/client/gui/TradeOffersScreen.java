package com.blockfinder.client.gui;

import com.blockfinder.util.Tr;

import com.blockfinder.client.Alerts;
import com.blockfinder.client.EntityTracker;
import com.blockfinder.client.TradeCache;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Every villager the player has traded with, grouped per villager, with the offers seen last time.
 * Clicking a villager (or one of its trades) tracks that villager.
 */
public class TradeOffersScreen extends Screen {

    private static final int ROW = 20;

    private static final class Row {
        final TradeCache.VillagerEntry villager;
        final TradeCache.Offer offer;

        Row(TradeCache.VillagerEntry villager, TradeCache.Offer offer) {
            this.villager = villager;
            this.offer = offer;
        }

        boolean header() {
            return this.offer == null;
        }
    }

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private int scroll;

    public TradeOffersScreen(Screen parent) {
        super(Component.literal(Tr.get("村民交易")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.rows.clear();
        List<TradeCache.VillagerEntry> villagers = new ArrayList<>(TradeCache.entries());
        villagers.sort(Comparator.comparing(entry -> entry.name, String.CASE_INSENSITIVE_ORDER));
        for (TradeCache.VillagerEntry villager : villagers) {
            this.rows.add(new Row(villager, null));
            for (TradeCache.Offer offer : villager.offers) {
                this.rows.add(new Row(villager, offer));
            }
        }
        this.addRenderableWidget(Button.builder(Component.literal(Tr.get("关闭")), button -> this.onClose())
                .bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
    }

    private void locate(TradeCache.VillagerEntry villager) {
        if (this.minecraft == null || this.minecraft.level == null) {
            return;
        }
        if (villager.uuid == null || villager.uuid.isEmpty()) {
            Alerts.pushQuiet(Tr.get("这个村民没有记录到身份"));
            return;
        }
        UUID id;
        try {
            id = UUID.fromString(villager.uuid);
        } catch (IllegalArgumentException error) {
            Alerts.pushQuiet(Tr.get("村民记录损坏"));
            return;
        }
        for (Entity entity : this.minecraft.level.entitiesForRendering()) {
            if (entity.getUUID().equals(id)) {
                EntityTracker.INSTANCE.track(entity);
                this.onClose();
                return;
            }
        }
        Alerts.pushQuiet(Tr.get("村民不在加载范围内"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);

        int left = Math.max(10, this.width / 2 - 220);
        int width = Math.min(440, this.width - 20);
        int top = 32;
        int bottom = this.height - 36;

        graphics.drawCenteredString(this.font, Tr.get("村民交易记录  村民 ") + countVillagers() + Tr.get(" 位 / 交易 ") + countOffers() + Tr.get(" 条"),
                this.width / 2, 10, 0xFFFFFFFF);
        graphics.fill(left - 2, top - 2, left + width + 2, bottom, 0x66000000);

        int visible = Math.max(1, (bottom - top) / ROW);
        int maxScroll = Math.max(0, this.rows.size() - visible);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

        graphics.enableScissor(left, top, left + width, bottom);
        for (int i = 0; i < visible; i++) {
            int index = this.scroll + i;
            if (index >= this.rows.size()) {
                break;
            }
            Row row = this.rows.get(index);
            int y = top + i * ROW;
            boolean hovered = mouseX >= left && mouseX < left + width && mouseY >= y && mouseY < y + ROW;
            if (row.header()) {
                graphics.fill(left, y, left + width, y + ROW - 1, hovered ? 0x5533AACC : 0x55334A5C);
                String name = row.villager.name.isEmpty() ? Tr.get("未知村民") : row.villager.name;
                graphics.drawString(this.font, name, left + 4, y + 5, 0xFFFFFFFF, false);
                String where = "@ " + row.villager.x + ", " + row.villager.y + ", " + row.villager.z
                        + Tr.get("  等级 ") + row.villager.level;
                graphics.drawString(this.font, where, left + 4 + this.font.width(name) + 10, y + 5, 0xFFB9D9C4, false);
                String seen = row.villager.lastSeen <= 0 ? "" : Tr.get("上次查看 ") + ago(row.villager.lastSeen);
                graphics.drawString(this.font, seen, left + width - 24 - this.font.width(seen), y + 5,
                        0xFF8FA0A8, false);
                graphics.drawString(this.font, "×", left + width - 16, y + 5, 0xFFFF8A8A, false);
            } else {
                if (hovered) {
                    graphics.fill(left, y, left + width, y + ROW - 1, 0x33FFFFFF);
                }
                TradeCache.Offer offer = row.offer;
                int x = left + 18;
                ItemStack costA = TradeCache.stack(offer.costA, offer.costACount);
                graphics.renderItem(costA, x, y + 2);
                graphics.drawString(this.font, "×" + offer.costACount, x + 18, y + 6, 0xFFE0E0E0, false);
                x += 44;
                if (!offer.costB.isEmpty()) {
                    ItemStack costB = TradeCache.stack(offer.costB, Math.max(1, offer.costBCount));
                    graphics.renderItem(costB, x, y + 2);
                    graphics.drawString(this.font, "×" + offer.costBCount, x + 18, y + 6, 0xFFE0E0E0, false);
                    x += 44;
                }
                graphics.drawString(this.font, "→", x, y + 6, 0xFFAAAAAA, false);
                x += 12;
                ItemStack result = TradeCache.stack(offer.result, offer.resultCount);
                graphics.renderItem(result, x, y + 2);
                String resultText = this.font.plainSubstrByWidth(result.getHoverName().getString(), 96)
                        + " ×" + offer.resultCount;
                boolean empty = offer.uses >= offer.maxUses;
                graphics.drawString(this.font, resultText, x + 18, y + 6, empty ? 0xFF9A9A9A : 0xFFFFFFFF, false);

                String uses = offer.uses + "/" + offer.maxUses;
                graphics.drawString(this.font, uses, left + width - 70, y + 6, 0xFF8FE3B0, false);
                graphics.drawString(this.font, empty ? Tr.get("缺货") : Tr.get("可交易"), left + width - 32, y + 6,
                        empty ? 0xFFFF6B6B : 0xFF8FE3B0, false);
            }
        }
        graphics.disableScissor();

        if (this.rows.isEmpty()) {
            graphics.drawCenteredString(this.font, Tr.get("还没有记录：打开一次村民的交易界面就会保存"),
                    this.width / 2, top + 10, 0xFF888888);
        }
        graphics.drawString(this.font, Tr.get("点村民（或它的交易）可追踪；点 × 删除该村民记录；补货由服务端计时"),
                left, this.height - 24, 0xFF777777, false);
    }

    private static String ago(long timestamp) {
        long seconds = Math.max(0, (System.currentTimeMillis() - timestamp) / 1000L);
        if (seconds < 60) {
            return seconds + Tr.get("秒前");
        }
        if (seconds < 3600) {
            return (seconds / 60) + Tr.get("分钟前");
        }
        return (seconds / 3600) + Tr.get("小时前");
    }

    private int countVillagers() {
        int count = 0;
        for (Row row : this.rows) {
            if (row.header()) {
                count++;
            }
        }
        return count;
    }

    private int countOffers() {
        return this.rows.size() - countVillagers();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int left = Math.max(10, this.width / 2 - 220);
            int width = Math.min(440, this.width - 20);
            int top = 32;
            int bottom = this.height - 36;
            int visible = Math.max(1, (bottom - top) / ROW);
            if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + visible * ROW) {
                int index = this.scroll + (int) ((mouseY - top) / ROW);
                if (index >= 0 && index < this.rows.size()) {
                    Row row = this.rows.get(index);
                    if (row.header() && mouseX >= left + width - 22) {
                        TradeCache.remove(row.villager);
                        this.rebuildWidgets();
                        return true;
                    }
                    this.locate(row.villager);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int visible = Math.max(1, (this.height - 36 - 32) / ROW);
        this.scroll = Mth.clamp(this.scroll - (int) Math.signum(delta), 0,
                Math.max(0, this.rows.size() - visible));
        return true;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        UiTheme.background(graphics, this.width, this.height);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
