package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;

/**
 * One frame of one shelf, in the shelf's own space (front at z=0 looking to -z, one block = 1).
 *
 * @param time  the shelf's age in ticks, with the partial tick
 * @param eye   the camera
 * @param right the camera's right and up axes, for sprites
 */
record RavenFrame(RavenShelfFx fx, PoseStack pose, MultiBufferSource buffers, float pt, float time, int light, Vec3 eye, Vector3f right, Vector3f up) {
}
