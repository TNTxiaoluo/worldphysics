package dev.worldphysics;

import dev.worldphysics.engine.Body;
import dev.worldphysics.joml.Vector3d;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.DamageSource;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;

/** Falling structures hurt whoever they hit, depending on how fast and how heavy they are. */
public final class Crushing {
    static final DamageSource CRUSHED = new DamageSource("worldphysics.crushed") {
    };
    /** Blocks per second below which a hit is only a shove. */
    private static final double HARMLESS = 2.5;
    private static final double TICK = 0.05;
    private static final double REACH = 0.1;

    private Crushing() {
    }

    static float damage(final double speed, final double mass) {
        return speed <= HARMLESS ? 0 : (float) ((speed - HARMLESS) * Math.min(5, 1 + Math.sqrt(mass)) * Config.crushDamage);
    }

    static void tick(final WorldServer world) {
        if (!Config.enabled || Config.crushDamage <= 0) {
            return;
        }
        for (final FallingStructure structure : new ArrayList<>(Structures.in(world))) {
            final Body body = structure.body;
            if (structure.isDead || body.asleep() || body.velocity.length() + body.spin.length() * structure.reach() <= HARMLESS) {
                continue;
            }
            for (final EntityLivingBase entity : world.getEntitiesWithinAABB(EntityLivingBase.class, structure.getEntityBoundingBox().grow(1),
                    e -> e.isEntityAlive() && !(e instanceof EntityPlayer && ((EntityPlayer) e).isSpectator()))) {
                float damage = damage(hitSpeed(structure, entity), body.mass);
                if (damage > 0) {
                    // A helmet takes some of it, as with anvils.
                    final ItemStack helmet = entity.getItemStackFromSlot(EntityEquipmentSlot.HEAD);
                    if (!helmet.isEmpty() && helmet.isItemStackDamageable() && entity.hurtResistantTime <= entity.maxHurtResistantTime / 2) {
                        helmet.damageItem((int) (damage * 4 + world.rand.nextFloat() * damage * 2), entity);
                        damage *= 0.75F;
                    }
                    entity.attackEntityFrom(CRUSHED, damage);
                }
            }
        }
    }

    /** How fast the structure closes in on the entity where it touches it now or within the next tick. */
    private static double hitSpeed(final FallingStructure structure, final EntityLivingBase entity) {
        final AxisAlignedBB body = entity.getEntityBoundingBox().grow(REACH);
        final double sx = body.maxX - body.minX, sy = body.maxY - body.minY, sz = body.maxZ - body.minZ;
        final Vec3d center = new Vec3d(body.minX + sx / 2, body.minY + sy / 2, body.minZ + sz / 2);
        final Vector3d middle = structure.body.position;
        final int layers = Math.max(2, (int) Math.ceil(sy / 0.4));
        double fastest = 0;
        for (int ix = 0; ix <= 2; ix++) {
            for (int iy = 0; iy <= layers; iy++) {
                for (int iz = 0; iz <= 2; iz++) {
                    final Vec3d point = new Vec3d(body.minX + sx * ix / 2, body.minY + sy * iy / layers, body.minZ + sz * iz / 2);
                    final Vector3d arm = new Vector3d(point.x - middle.x, point.y - middle.y, point.z - middle.z);
                    final Vector3d velocity = structure.body.spin.cross(arm, new Vector3d()).add(structure.body.velocity);
                    final Vec3d inward = center.subtract(point).normalize();
                    final double speed = velocity.x * inward.x + velocity.y * inward.y + velocity.z * inward.z;
                    if (speed > Math.max(fastest, HARMLESS) && (isSolid(structure, point)
                            || isSolid(structure, point.subtract(velocity.x * TICK, velocity.y * TICK, velocity.z * TICK)))) {
                        fastest = speed;
                    }
                }
            }
        }
        return fastest;
    }

    private static boolean isSolid(final FallingStructure structure, final Vec3d point) {
        final Vec3d local = structure.toLocal(point);
        final BlockPos pos = new BlockPos(local);
        final int cell = structure.cell(pos.getX(), pos.getY(), pos.getZ());
        // a crown only brushes past
        return cell >= 0 && !Kind.of(structure.states[cell]).leaf && Shapes.contains(structure.boxes(cell), local.x - pos.getX(), local.y - pos.getY(), local.z - pos.getZ());
    }
}
