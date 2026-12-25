package com.example.wardenbond;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.warden.WardenAi;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class WardenBond implements ModInitializer {
    @Override
    public void onInitialize() {
        // Погибший Варден отдаёт содержимое сумки и сундук
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof Warden warden && entity.level() instanceof ServerLevel level) {
                dropBag(level, warden, ((Bonded) warden).wardenbond$data());
            }
        });
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (!(entity instanceof Warden warden) || !(world instanceof ServerLevel level)
                    || !(player instanceof ServerPlayer sp) || hand != InteractionHand.MAIN_HAND
                    || player.isSpectator()) {
                return InteractionResult.PASS;
            }
            if (warden.hasPose(Pose.EMERGING) || warden.hasPose(Pose.DIGGING)) return InteractionResult.PASS;

            BondData d = ((Bonded) warden).wardenbond$data();
            ItemStack stack = player.getItemInHand(hand);

            if (d.owner != null && !d.owner.equals(player.getUUID())) {
                say(sp, "Этот Варден связан с другим игроком.");
                return InteractionResult.SUCCESS;
            }
            if (!d.tamed) return tame(level, sp, warden, d, stack);
            return care(level, sp, warden, d, stack);
        });
    }

    private static InteractionResult tame(ServerLevel level, ServerPlayer player, Warden warden,
                                          BondData d, ItemStack stack) {
        if (!stack.is(Items.ECHO_SHARD)) return InteractionResult.PASS;
        if (!player.isShiftKeyDown()) {
            say(player, "Подходите тихо: присядьте (Shift).");
            return InteractionResult.SUCCESS;
        }
        if (d.feedCooldown > 0) {
            say(player, "Варден ещё изучает прошлый дар...");
            return InteractionResult.SUCCESS;
        }
        stack.consume(1, player);
        d.owner = player.getUUID();
        d.feedCooldown = 200;
        d.addTrust(15);
        warden.setPersistenceRequired();
        warden.clearAnger(player);
        warden.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        WardenAi.setDigCooldown(warden);
        hearts(level, warden);

        if (d.trust >= 100) {
            d.tamed = true;
            d.trust = 50;
            warden.getNavigation().stop();
            say(player, "Варден признал вас! Доверие 50/100.");
        } else {
            say(player, "Доверие: " + d.trust + "/100");
        }
        return InteractionResult.SUCCESS;
    }

    private static InteractionResult care(ServerLevel level, ServerPlayer player, Warden warden,
                                          BondData d, ItemStack stack) {
        if (stack.is(Items.SCULK) || stack.is(Items.ECHO_SHARD)) {
            if (d.feedCooldown > 0) {
                say(player, "Варден пока не голоден.");
                return InteractionResult.SUCCESS;
            }
            boolean shard = stack.is(Items.ECHO_SHARD);
            stack.consume(1, player);
            d.feedCooldown = 600;
            d.addTrust(shard ? 8 : 2);
            warden.heal(shard ? 100.0F : 25.0F);
            if (d.addXp(shard ? 40 : 8)) WardenBrain.levelUp(level, player, warden, d);
            hearts(level, warden);
            status(player, warden, d);
        } else if (stack.is(Items.STICK)) {
            d.mode = BondData.Mode.values()[(d.mode.ordinal() + 1) % BondData.Mode.values().length];
            d.guardPos = warden.position();
            warden.getNavigation().stop();
            say(player, "Режим: " + d.mode.title);
        } else if (stack.is(Items.CHEST) && !d.hasChest) {
            if (d.trust < 70) {
                say(player, "Сундук можно надеть с доверия 70.");
            } else {
                stack.consume(1, player);
                d.hasChest = true;
                say(player, "Сумка надета. Открыть: Shift + ПКМ пустой рукой.");
            }
        } else if (stack.is(Items.SADDLE)) {
            if (d.trust < 80) {
                say(player, "Прокатиться можно с доверия 80.");
            } else {
                warden.getNavigation().stop();
                player.startRiding(warden);
            }
        } else if (stack.isEmpty() && player.isShiftKeyDown()) {
            if (d.hasChest) {
                player.openMenu(new SimpleMenuProvider(
                        (id, inventory, p) -> ChestMenu.threeRows(id, inventory, d.bag),
                        Component.literal("Сумка Вардена")));
            } else {
                say(player, "Сначала наденьте сундук (доверие 70).");
            }
        } else if (stack.isEmpty()) {
            if (d.trust >= 60 && d.petCooldown == 0) {
                d.addTrust(3);
                d.petCooldown = 1200;
                hearts(level, warden);
                warden.playSound(SoundEvents.WARDEN_AMBIENT, 1.0F, 1.4F);
                say(player, "Вы погладили Вардена. Доверие: " + d.trust + "/100");
            } else {
                status(player, warden, d);
            }
        } else {
            return InteractionResult.PASS;
        }
        return InteractionResult.SUCCESS;
    }

    private static void status(ServerPlayer player, Warden warden, BondData d) {
        String xp = d.level >= BondData.MAX_LEVEL ? "макс." : d.xp + "/" + d.xpToNext();
        say(player, d.stage() + " " + d.trust + "/100 | ур. " + d.level + " (" + xp + ") | HP "
                + (int) warden.getHealth() + " | " + d.mode.title);
    }

    public static void dropBag(ServerLevel level, Warden warden, BondData d) {
        if (!d.hasChest) return;
        Containers.dropContents(level, warden, d.bag);
        d.bag.clearContent();
        Containers.dropItemStack(level, warden.getX(), warden.getY(), warden.getZ(), new ItemStack(Items.CHEST));
        d.hasChest = false;
    }

    static void say(ServerPlayer player, String text) {
        player.sendOverlayMessage(Component.literal(text));
    }

    private static void hearts(ServerLevel level, Warden warden) {
        level.sendParticles(ParticleTypes.HEART, warden.getX(), warden.getY() + 2.5, warden.getZ(),
                8, 0.6, 0.4, 0.6, 0.0);
    }
}
