package eu.pb4.universalshops.gui.selling;

import eu.pb4.sgui.api.ClickType;
import eu.pb4.sgui.api.gui.SlotBasedGui;
import eu.pb4.universalshops.other.USUtil;
import eu.pb4.universalshops.other.TextUtil;
import eu.pb4.universalshops.registry.TradeShopBlockEntity;
import eu.pb4.universalshops.trade.StockHandler;
import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

public class SingleItemShopGui extends SingleGenericShopGui {
    public SingleItemShopGui(ServerPlayer player, TradeShopBlockEntity blockEntity) {
        super(player, blockEntity);
    }

    @Override
    protected Component getMainText() {
        var stock = (StockHandler.SingleItem) this.be.stockHandler;
        return USUtil.asText(stock.value, stock.amount);
    }

    protected void buyItem(int i, ClickType clickType, ContainerInput slotActionType, SlotBasedGui gui) {
        var stockHandler = (StockHandler.SingleItem) this.be.stockHandler;

        var stockCount = this.be.stockHandler.getMaxAmount(player);

        if (stockCount != 0) {
            var toInventory = clickType.shift || stockHandler.amount > stockHandler.value.getMaxStackSize();
            var count = stockHandler.transfer(true, stockHandler.amount,
                    toInventory
                            ? USUtil.addToInventory(USUtil.copyInventory(this.player.getInventory().getNonEquipmentItems()))
                            : USUtil.addToInventory(NonNullList.of(ItemStack.EMPTY, this.player.containerMenu.getCarried().copy()))
            );

            if (count >= stockHandler.amount) {
                var paymentCheck = this.be.priceHandler.payFor(player, true);
                if (paymentCheck.success()) {
                    stockHandler.transfer(false, toInventory ? USUtil.addToInventory(this.player.getInventory().getNonEquipmentItems()) : USUtil.mergeIntoCursor(this.player.containerMenu));
                    this.playClickSound();
                    this.updateValueDisplays();
                    this.markDirty();
                } else {
                    this.playDismissSound();
                    this.player.sendSystemMessage(TextUtil.prefix(Component.empty().append(paymentCheck.failureMessage()).withStyle(ChatFormatting.RED)));
                    this.setTempTitle(Component.empty().append(paymentCheck.failureMessage()).withStyle(ChatFormatting.DARK_RED));
                }
            } else {
                var text = TextUtil.text(toInventory ? "not_enough_inventory_space" : "not_enough_stack_space");
                this.player.sendSystemMessage(TextUtil.prefix(text.copy().withStyle(ChatFormatting.RED)));
                this.setTempTitle(text.withStyle(ChatFormatting.DARK_RED));
                this.playDismissSound();
            }
        } else {
            var text = TextUtil.text("not_enough_stock");
            this.player.sendSystemMessage(TextUtil.prefix(text.copy().withStyle(ChatFormatting.RED)));
            this.setTempTitle(text.withStyle(ChatFormatting.DARK_RED));
            this.playDismissSound();
        }
    }

    @Override
    public TradeShopBlockEntity getBE() {
        return this.be;
    }
}
