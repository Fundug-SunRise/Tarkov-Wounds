package com.tarkovwounds.item;

import com.tarkovwounds.core.Treatment;
import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.registry.ModEntities;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import java.util.function.Supplier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Medical items and the training-dummy spawn egg of the mod. Registry ids: {@code bandage},
 * {@code tourniquet}, {@code medkit}, {@code large_medkit}, {@code sterile_dressing}, {@code surgical_kit}, {@code splint}, {@code saline},
 * {@code blood_bag}, {@code painkiller}, {@code adrenaline}, {@code training_dummy_spawn_egg}.
 * Models, textures, recipes and translations are supplied by the resource side of the project.
 */
public final class ModItems {
    private ModItems() {
    }

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TarkovWounds.MOD_ID);

    public static final DeferredItem<Item> BANDAGE = register(Treatment.BANDAGE, 16);
    public static final DeferredItem<Item> TOURNIQUET = register(Treatment.TOURNIQUET, 16);
    // Reuse the original registry id so existing saves retain their kits.
    public static final DeferredItem<MedicalCaseItem> SMALL_CASE = ITEMS.register("medkit", () -> new MedicalCaseItem(2));
    public static final DeferredItem<MedicalCaseItem> LARGE_CASE = ITEMS.register("large_medkit", () -> new MedicalCaseItem(6));
    public static final DeferredItem<Item> DRESSING = register(Treatment.STERILE_DRESSING, 16);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU,TarkovWounds.MOD_ID);
    public static final Supplier<MenuType<MedicalCaseMenu>> CASE_MENU = MENUS.register("medical_case",
        () -> IMenuTypeExtension.create((id, inv, buf) -> new MedicalCaseMenu(id,inv,buf.readVarInt(),buf.readVarInt())));
    public static final DeferredItem<Item> SURGICAL_KIT = register(Treatment.SURGICAL_KIT, 4);
    public static final DeferredItem<Item> SPLINT = register(Treatment.SPLINT, 8);
    public static final DeferredItem<Item> SALINE = register(Treatment.SALINE, 8);
    public static final DeferredItem<Item> BLOOD_BAG = register(Treatment.BLOOD_BAG, 4);
    public static final DeferredItem<Item> PAINKILLER = register(Treatment.PAINKILLER, 16);
    public static final DeferredItem<Item> ADRENALINE = register(Treatment.ADRENALINE, 8);

    /**
     * Spawn egg of the training dummy. Items are registered after entity types (BuiltInRegistries
     * order), so ModEntities.TRAINING_DUMMY is already available when this supplier runs.
     */
    @SuppressWarnings("deprecation") // SpawnEggItem(EntityType, int, int, Properties) is the 1.21.1 constructor
    public static final DeferredItem<SpawnEggItem> TRAINING_DUMMY_SPAWN_EGG = ITEMS.register("training_dummy_spawn_egg",
            () -> new SpawnEggItem(ModEntities.TRAINING_DUMMY.get(), 0x1B1B1F, 0xFF7A18, new Item.Properties()) {
                @Override public net.minecraft.world.InteractionResult useOn(net.minecraft.world.item.context.UseOnContext c) {
                    var r=super.useOn(c);
                    if(r.consumesAction()) com.tarkovwounds.api.FieldAction.startDummy(c.getPlayer());
                    return r;
                }
                @Override public net.minecraft.world.InteractionResultHolder<net.minecraft.world.item.ItemStack> use(
                        net.minecraft.world.level.Level l,net.minecraft.world.entity.player.Player p,net.minecraft.world.InteractionHand h) {
                    var r=super.use(l,p,h);
                    if(r.getResult().consumesAction()) com.tarkovwounds.api.FieldAction.startDummy(p);
                    return r;
                }
            });

    private static DeferredItem<Item> register(Treatment kind, int maxStackSize) {
        return ITEMS.register(kind.id(), () -> new MedicalItem(kind, new Item.Properties().stacksTo(maxStackSize)));
    }

    /**
     * Registers the deferred item registry and the creative tab listener on the mod event bus.
     * Called from {@code ServerWoundHandler.init}.
     */
    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        MENUS.register(modBus);
        TABS.register(modBus);
    }

    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB,TarkovWounds.MOD_ID);
    public static final Supplier<CreativeModeTab> MEDICINE = TABS.register("medicine", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.tarkovwounds.medicine"))
            .icon(() -> LARGE_CASE.get().getDefaultInstance())
            .displayItems((parameters,output) -> {
                output.accept(BANDAGE.get());
                output.accept(TOURNIQUET.get());
                output.accept(SMALL_CASE.get());
                output.accept(LARGE_CASE.get());
                output.accept(DRESSING.get());
                output.accept(SURGICAL_KIT.get());
                output.accept(SPLINT.get());
                output.accept(SALINE.get());
                output.accept(BLOOD_BAG.get());
                output.accept(PAINKILLER.get());
                output.accept(ADRENALINE.get());
                output.accept(TRAINING_DUMMY_SPAWN_EGG.get());
            }).build());
}
