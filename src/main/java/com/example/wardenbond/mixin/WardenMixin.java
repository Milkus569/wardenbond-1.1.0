package com.example.wardenbond.mixin;

import com.example.wardenbond.BondData;
import com.example.wardenbond.Bonded;
import com.example.wardenbond.WardenBond;
import com.example.wardenbond.WardenBrain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Warden.class)
public abstract class WardenMixin extends Monster implements Bonded {
    protected WardenMixin(EntityType<? extends Monster> type, Level level) { super(type, level); }

    @Unique private final BondData wardenbond$bond = new BondData();
    @Unique private LivingEntity wardenbond$target;

    @Override
    public BondData wardenbond$data() { return wardenbond$bond; }

    @Inject(method = "customServerAiStep", at = @At("HEAD"), cancellable = true)
    private void wardenbond$ai(ServerLevel level, CallbackInfo ci) {
        BondData d = wardenbond$bond;
        if (d.feedCooldown > 0) d.feedCooldown--;
        if (d.attackCooldown > 0) d.attackCooldown--;
        if (d.boomCooldown > 0) d.boomCooldown--;
        if (d.echoCooldown > 0) d.echoCooldown--;
        if (d.petCooldown > 0) d.petCooldown--;
        if (!d.tamed) return;
        wardenbond$target = WardenBrain.tick(level, (Warden) (Object) this, d, wardenbond$target);
        ci.cancel(); // без ванильной ярости, тьмы и закапывания
    }

    @Inject(method = "canTargetEntity", at = @At("HEAD"), cancellable = true)
    private void wardenbond$spareOwner(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        BondData d = wardenbond$bond;
        if (entity != null && d.owner != null && (d.tamed || d.trust >= 30)
                && d.owner.equals(entity.getUUID())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void wardenbond$betrayal(ServerLevel level, DamageSource source, float amount,
                                     CallbackInfoReturnable<Boolean> cir) {
        BondData d = wardenbond$bond;
        Entity attacker = source.getEntity();
        if (!cir.getReturnValue() || d.owner == null || attacker == null
                || !d.owner.equals(attacker.getUUID())) return;
        d.addTrust(-10);
        if (d.trust == 0) { // связь разорвана, уровень сохраняется
            ejectPassengers();
            WardenBond.dropBag(level, (Warden) (Object) this, d);
            d.tamed = false;
            d.owner = null;
            wardenbond$target = null;
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void wardenbond$save(ValueOutput output, CallbackInfo ci) {
        wardenbond$bond.save(output);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void wardenbond$load(ValueInput input, CallbackInfo ci) {
        wardenbond$bond.load(input);
    }

    // Езда верхом. Посадить игрока может только мод (седло, доверие 80+)
    @Override
    public LivingEntity getControllingPassenger() {
        return getFirstPassenger() instanceof Player player ? player : null;
    }

    @Override
    protected void tickRidden(Player player, Vec3 input) {
        super.tickRidden(player, input);
        setRot(player.getYRot(), player.getXRot() * 0.5F);
        yRotO = yBodyRot = yHeadRot = getYRot();
    }

    @Override
    protected Vec3 getRiddenInput(Player player, Vec3 input) {
        float forward = player.zza > 0 ? player.zza : player.zza * 0.25F;
        return new Vec3(player.xxa * 0.5F, 0.0, forward);
    }

    @Override
    protected float getRiddenSpeed(Player player) {
        return (float) getAttributeValue(Attributes.MOVEMENT_SPEED);
    }
}
