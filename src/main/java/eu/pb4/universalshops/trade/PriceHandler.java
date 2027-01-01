package eu.pb4.universalshops.trade;

import eu.pb4.common.economy.api.CommonEconomy;
import eu.pb4.common.economy.api.EconomyAccount;
import eu.pb4.common.economy.api.EconomyCurrency;
import eu.pb4.sgui.api.elements.GuiElement;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.elements.GuiElementBuilderCreator;
import eu.pb4.sgui.api.gui.GuiLike;
import eu.pb4.sgui.api.gui.SimpleGui;
import eu.pb4.universalshops.gui.*;
import eu.pb4.universalshops.gui.setup.ItemModificatorGui;
import eu.pb4.universalshops.gui.setup.VirtualBalanceSettingsGui;
import eu.pb4.universalshops.other.EmptyInventory;
import eu.pb4.universalshops.other.USUtil;
import eu.pb4.universalshops.other.TextUtil;
import eu.pb4.universalshops.registry.TradeShopBlockEntity;
import net.minecraft.world.item.ItemStackTemplate;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.*;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public abstract class PriceHandler extends GenericHandler {
    public static final Map<String, eu.pb4.universalshops.trade.PriceHandler.Definition> TYPES_MAP = new HashMap<>();
    public static final List<eu.pb4.universalshops.trade.PriceHandler.Definition> TYPES = new ArrayList<>();

    protected PriceHandler(PriceHandler.Definition  definition, TradeShopBlockEntity blockEntity) {
        super(definition, blockEntity);
    }

    public static void init() {
    }

    public abstract Result payFor(ServerPlayer player, boolean canTake);

    public final void writeData(ValueOutput view) {
        view.putString("PriceType", this.definition.type);
        writeValueData(view.child("PriceValue"));
    }

    public static PriceHandler readView(ValueInput view, TradeShopBlockEntity blockEntity) {
        var type = view.getStringOr("PriceType", "");

        var definition = TYPES_MAP.get(type);

        return definition != null ? definition.createFromData(view.childOrEmpty("PriceValue"), blockEntity) : Invalid.DEFINITION.createInitial(blockEntity);
    }

    public static void register(PriceHandler.Definition  definition) {
        TYPES.add(definition);
        TYPES_MAP.put(definition.type, definition);
    }

    public boolean usesInventory() {
        return false;
    }

    @Override
    public boolean canSwitch() {
        return this.getInventory().isEmpty();
    }

    public Container getInventory() {
        return EmptyInventory.INSTANCE;
    }

    public void openInventory(ServerPlayer player, Runnable closeRunnable) {}

    public static abstract class Definition extends GenericHandler.Definition<PriceHandler> {
        public Definition(String type, Item icon) {
            this(type, TextUtil.of("pricehandler", type), icon::getDefaultInstance);
        }

        public Definition(String type, Component displayName, Supplier<ItemStack> icon) {
            super(type, displayName, icon);
        }
    }

    public record Result(boolean success, @Nullable Component failureMessage) {
        public static Result failed(Component value) {
            return new Result(false, value);
        }

        public static Result successful() {
            return new Result(true, null);
        }
    }

    public static final class Invalid extends PriceHandler {
        public static final PriceHandler.Definition DEFINITION = new PriceHandler.Definition("invalid", TextUtil.text("not_set"), GuiElements.HEAD_QUESTION_MARK::asStack) {
            @Override
            public PriceHandler createFromData(ValueInput view, TradeShopBlockEntity blockEntity) {
                return new Invalid(this, blockEntity);
            }

            @Override
            public PriceHandler createInitial(TradeShopBlockEntity blockEntity) {
                return new Invalid(this, blockEntity);
            }

            @Override
            public boolean canUse(ServerPlayer player) {
                return false;
            }
        };

        protected Invalid(PriceHandler.Definition create, TradeShopBlockEntity blockEntity) {
            super(create, blockEntity);
        }

        @Override
        public Result payFor(ServerPlayer player, boolean canTake) {
            return Result.failed(Component.translatable("todo"));
        }

        @Override
        public ItemStack icon() {
            return GuiElements.HEAD_QUESTION_MARK.asStack();
        }

        @Override
        public boolean isSetup() {
            return false;
        }

        @Override
        protected void writeValueData(ValueOutput view) {

        }

        @Override
        public Component getText() {
            return TextUtil.text("not_set").withStyle(ChatFormatting.RED);
        }

        @Override
        public int getMaxAmount(ServerPlayer player) {
            return 0;
        }
    }

    public static final class SingleItem extends PriceHandler implements ItemModificatorGui.ItemStackHolder {
        public static final PriceHandler.Definition DEFINITION = new PriceHandler.Definition("items", Items.DIAMOND) {
            @Override
            public PriceHandler createFromData(ValueInput view, TradeShopBlockEntity blockEntity) {
                var stack = view.read("Value", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
                var x = new SingleItem(this, stack, view.getIntOr("Amount", stack.getCount()), blockEntity);

                x.currencyInventory.fromItemList(view.listOrEmpty("CurrencyContainer", ItemStack.OPTIONAL_CODEC));
                return x;
            }

            @Override
            public PriceHandler createInitial(TradeShopBlockEntity blockEntity) {
                return new SingleItem(this, ItemStack.EMPTY, 1, blockEntity);
            }
        };

        private ItemStack value;
        private int amount;
        public final SimpleContainer currencyInventory = new SimpleContainer(27) {
            @Override
            public void setChanged() {
                super.setChanged();
                SingleItem.this.shop.setChanged();
            }
        };


        protected SingleItem(PriceHandler.Definition  creator, ItemStack initialValue, int amount, TradeShopBlockEntity blockEntity) {
            super(creator, blockEntity);
            this.value = initialValue.copyWithCount(1);
            this.amount = Math.max(1, amount);
        }

        @Override
        public GuiElement getSetupElement() {
            return ItemModificatorGui.stackHolderElement(this, true);
        }

        @Override
        public boolean usesInventory() {
            return true;
        }

        @Override
        public Container getInventory() {
            return this.currencyInventory;
        }

        @Override
        public void openInventory(ServerPlayer player, Runnable closeRunnable) {
            var gui = new SimpleGui(MenuType.GENERIC_9x4, player, false) {
                @Override
                public void close() {
                    this.close(true);
                }

                @Override
                public void onManualClose() {
                    closeRunnable.run();
                    super.onManualClose();
                }
            };

            gui.setTitle(ExtraGui.texture(player, GuiBackground.SELECTOR).append(TextUtil.gui("shop.currency_storage")));

            for (int i = 0; i < this.currencyInventory.getContainerSize(); i++) {
                gui.setSlot(i, new CurrencySlot(this.currencyInventory, i));
            }

            if (!ExtraGui.hasTexture(player)) {
                for (int i = 0; i < 9; i++) {
                    gui.setSlot(9 * 3 + i, GuiElements.FILLER);
                }
            }

            gui.setSlot(9 * 3 + 8, GuiElements.BACK);

            gui.open();
        }

        @Override
        public boolean canSwitch() {
            return this.currencyInventory.isEmpty();
        }

        @Override
        public Component getText() {
            return USUtil.asText(this.value, this.amount);
        }

        @Override
        public int getMaxAmount(ServerPlayer player) {
            var a = USUtil.transfer(player.getInventory(), this::equalsValue, Integer.MAX_VALUE, true, USUtil.ALWAYS_ALLOW);
            return a / this.amount;
        }

        @Override
        public Result payFor(ServerPlayer player, boolean canTake) {
            var chest = USUtil.copyInventory(this.currencyInventory);

            var count = USUtil.transfer(player.getInventory(), this::equalsValue, this.amount, true, this.shop.isAdmin() ? USUtil.ALWAYS_ALLOW : USUtil.addToInventory(chest));

            if (count >= this.amount) {
                if (canTake) {
                    USUtil.transfer(player.getInventory(), this::equalsValue, this.amount, false, this.shop.isAdmin() ? USUtil.ALWAYS_ALLOW : USUtil.addToInventory(this.currencyInventory));
                }

                return Result.successful();
            }

            return Result.failed(TextUtil.text(USUtil.canInsert(chest, this.value, this.amount)  ? "not_enough_currency" : "not_enough_shop_storage_space",
                    this.value.getHoverName().copy().withStyle(x -> this.value.isEmpty() ? x : x.withHoverEvent(new HoverEvent.ShowItem(ItemStackTemplate.fromNonEmptyStack(this.value)))),
                    this.amount, count));
        }

        private boolean equalsValue(ItemStack stack) {
            return USUtil.areStacksMatching(this.value, stack);
        }

        @Override
        public ItemStack icon() {
            return USUtil.displayStack(this.value, this.amount);
        }

        @Override
        public GuiElement getAccessElement() {
            return this.shop.isAdmin() ? GuiElements.FILLER.build() : GuiElements.CURRENCY_INVENTORY.build();
        }

        @Override
        public boolean isSetup() {
            return !this.value.isEmpty();
        }

        @Override
        protected void writeValueData(ValueOutput view) {
            if (!this.value.isEmpty()) {
                view.store("Value", ItemStack.OPTIONAL_CODEC, this.value);
                view.putInt("Amount", this.amount);
            }
            this.currencyInventory.storeAsItemList(view.list("CurrencyContainer", ItemStack.OPTIONAL_CODEC));
        }

        @Override
        public ItemStack getItemStack() {
            return this.value;
        }

        @Override
        public void setItemStack(ItemStack stack) {
            this.value = stack.copyWithCount(1);
            this.amount = Math.max(1, stack.getCount());
            this.shop.setChanged();
        }

        @Override
        public int getAmount() {
            return this.amount;
        }

        @Override
        public void setAmount(int amount) {
            this.amount = Math.max(1, amount);
            this.shop.setChanged();
        }
    }

    public static final class Free extends PriceHandler {
        public static final PriceHandler.Definition DEFINITION = new PriceHandler.Definition("free", Items.OXEYE_DAISY) {
            @Override
            public PriceHandler createFromData(ValueInput view, TradeShopBlockEntity blockEntity) {
                return new Free(this, blockEntity);
            }

            @Override
            public PriceHandler createInitial(TradeShopBlockEntity blockEntity) {
                return new Free(this, blockEntity);
            }
        };
        
        protected Free(PriceHandler.Definition  definition, TradeShopBlockEntity blockEntity) {
            super(definition, blockEntity);
        }

        @Override
        public boolean canSwitch() {
            return true;
        }

        @Override
        public Component getText() {
            return TextUtil.text("free");
        }

        @Override
        public int getMaxAmount(ServerPlayer player) {
            return Integer.MAX_VALUE;
        }

        @Override
        public Result payFor(ServerPlayer player, boolean canTake) {
            return Result.successful();
        }

        @Override
        public ItemStack icon() {
            var i = DEFINITION.icon.get();
            i.set(DataComponents.ITEM_NAME, this.getText());
            return i;
        }

        @Override
        public boolean isSetup() {
            return true;
        }

        @Override
        protected void writeValueData(ValueOutput view) {

        }
    }

    public static final class VirtualBalance extends PriceHandler implements VirtualBalanceSettingsGui.Controller {
        public static final PriceHandler.Definition DEFINITION = new PriceHandler.Definition("virtual_balance", Items.SUNFLOWER) {
            @Override
            public PriceHandler createFromData(ValueInput view, TradeShopBlockEntity blockEntity) {
                return new VirtualBalance(this, Identifier.tryParse(view.getStringOr("Currency", "")),
                        view.getLongOr("Value", 0), view.getLongOr("Stored", 0), blockEntity);
            }

            @Override
            public PriceHandler createInitial(TradeShopBlockEntity blockEntity) {
                return new VirtualBalance(this, null, 0, 0, blockEntity);
            }

            @Override
            public boolean canUse(ServerPlayer player) {
                return !CommonEconomy.getCurrencies(player.level().getServer()).isEmpty();
            }
        };
        private static final GuiElementBuilderCreator<?> SETTINGS = new GuiElementBuilder(Items.STAINED_GLASS_PANE.green()).setName(TextUtil.text("configure")).setCallback((a, b, c, g) -> {
            if (g instanceof ShopGui gui) {
                gui.playClickSound();
                new VirtualBalanceSettingsGui(gui.getPlayer(), gui.getBE(), (VirtualBalanceSettingsGui.Controller) gui.getBE().priceHandler);
            }
        });
        @Nullable
        public Identifier currency;
        public long cost;
        public long storedMoney;
        public final WeakHashMap<ServerPlayer, Identifier> usedAccounts = new WeakHashMap<>();

        protected VirtualBalance(PriceHandler.Definition  definition, Identifier account, long price, long stored, TradeShopBlockEntity blockEntity) {
            super(definition, blockEntity);
            this.currency = account;
            this.cost = price;
            this.storedMoney = stored;
        }

        @Override
        public boolean canSwitch() {
            return this.storedMoney <= 0;
        }

        @Override
        public Component getText() {
            var ac = getCurrency();

            return ac != null ? ac.formatValueComponent(this.cost, false) : Component.empty();
        }

        public EconomyCurrency getCurrency() {
            return CommonEconomy.getCurrency(this.shop.getLevel().getServer(), this.currency);
        }

        @Override
        public int getMaxAmount(ServerPlayer player) {
            var ac = getSelectedAccount(player);

            return ac != null ? (int) (ac.balance().divide(BigInteger.valueOf(this.cost)).intValue()) : 0;
        }

        @Override
        public Result payFor(ServerPlayer player, boolean canTake) {
            var admin = this.shop.isAdmin();
            var pac = getSelectedAccount(player);

            if (pac != null) {
                if (!admin && this.storedMoney + this.cost <= 0) {
                    return Result.failed(TextUtil.text("virtual_money.cant_store"));
                }

                var transaction = pac.decreaseBalance(this.cost);
                if (transaction.isFailure()) {
                    return Result.failed(TextUtil.text("virtual_money.not_enough_money", transaction.message()));
                }

                if (!admin) {
                    this.storedMoney += this.cost;
                }
                this.shop.setChanged();
                return Result.successful();
            }

            return Result.failed(TextUtil.text("virtual_money.no_account", this.currency));
        }

        @Override
        public ItemStack icon() {
            var ac = getCurrency();

            if (ac != null) {
                var icon = ac.icon();

                icon.set(DataComponents.ITEM_NAME, ac.formatValueComponent(this.cost, false));

                return icon;
            }

            return GuiElements.HEAD_QUESTION_MARK.asStack();
        }

        @Override
        public GuiElement getSetupElement() {
            return SETTINGS.build();
        }

        @Override
        public GuiElement getAccessElement() {
            return new GuiElementBuilder(Items.CHEST)
                    .setName(TextUtil.gui("virtual_balance.collect"))
                    .addLoreLine(TextUtil.gui("virtual_balance.stored", this.getCurrency().formatValueComponent(this.storedMoney, false).copy().withStyle(ChatFormatting.WHITE)).withStyle(ChatFormatting.YELLOW))
                    .setCallback((x, y, z, g) -> {
                        var gui = (ShopGui) g;
                        gui.playClickSound();
                        var ac = this.getSelectedAccount(g.getPlayer());

                        if (ac.increaseBalance(this.storedMoney).isSuccessful()) {
                            this.storedMoney = 0;
                            this.shop.setChanged();
                        }
                    })
                    .build();
        }

        @Override
        public GuiElement getUserElement() {
            return new GuiElement() {
                @Override
                public ItemStack getItemStack() {
                    return ItemStack.EMPTY;
                }

                @Override
                public ItemStack getItemStackForDisplay(GuiLike gui) {
                    var ac = VirtualBalance.this.getSelectedAccount(gui.getPlayer());


                    return GuiElementBuilder.from(ac != null ? ac.accountIcon() : GuiElements.HEAD_QUESTION_MARK.asStack())
                            .setName(TextUtil.gui("virtual_balance.selected_account", (ac != null ? ac.name().copy() : TextUtil.text("not_set")).withStyle(ChatFormatting.GRAY)))
                            .addLoreLine(TextUtil.gui("virtual_balance.balance", (ac != null ? ac.formattedBalance().copy() : TextUtil.text("not_set")).withStyle(ChatFormatting.WHITE)).withStyle(ChatFormatting.YELLOW))
                            .addLoreLine(Component.empty())
                            .addLoreLine(Component.empty()
                                    .append(Component.literal("» ").withStyle(ChatFormatting.DARK_GRAY))
                                    .append(TextUtil.gui("setup.click_to_change_mode.1")).withStyle(ChatFormatting.GRAY)
                            )
                            .addLoreLine(Component.empty()
                                    .append(Component.literal("   ").withStyle(ChatFormatting.DARK_GRAY))
                                    .append(TextUtil.gui("setup.click_to_change_mode.2")).withStyle(ChatFormatting.GRAY)
                            )
                            .hideDefaultTooltip()
                            .asStack();
                }

                @Override
                public ClickCallback getGuiCallback() {
                    return (x, type, z, g) -> {
                        var gui = (ShopGui) g;

                        var accounts = List.copyOf(CommonEconomy.getAccounts(g.getPlayer(), VirtualBalance.this.getCurrency()));
                        var current = getSelectedAccount(g.getPlayer());

                        if (accounts.isEmpty() || current == null) {
                            gui.playDismissSound();
                            return;
                        }
                        gui.playClickSound();


                        int dir = type.shift ? -1 : 1;
                        gui.playClickSound();

                        var size = accounts.size();
                        VirtualBalance.this.usedAccounts.put(gui.getPlayer(), accounts.get((size + accounts.indexOf(current) + dir) % size).id());
                    };
                }
            };
        }

        private EconomyAccount getSelectedAccount(ServerPlayer player) {
            var identifier = this.usedAccounts.get(player);
            if (identifier != null) {
                var account = CommonEconomy.getAccount(player, identifier);

                if (account != null && account.currency() == this.getCurrency()) {
                    return account;
                }
            }

            return CommonEconomy.getAccounts(player, this.getCurrency()).stream().sorted(Comparator.comparing(x -> x.balance().negate())).findFirst().orElse(null);
        }

        @Override
        public boolean isSetup() {
            return this.cost > 0 && this.currency != null && (this.shop.owner != null || this.shop.isAdmin()) && getCurrency() != null;
        }

        @Override
        protected void writeValueData(ValueOutput view) {
            if (this.currency != null) {
                view.putString("Currency", this.currency.toString());
            }

            view.putLong("Value", this.cost);
            view.putLong("Stored", this.storedMoney);
        }

        @Override
        public void setValue(long value) {
            this.cost = value;
        }

        @Override
        public long getValue() {
            return this.cost;
        }

        @Override
        public void setCurrencyId(Identifier identifier) {
            this.currency = identifier;
        }

        @Override
        public Identifier getCurrencyId() {
            return this.currency;
        }
    }

    static {
        register(Invalid.DEFINITION);
        register(SingleItem.DEFINITION);
        register(Free.DEFINITION);
        register(VirtualBalance.DEFINITION);
    }
}
