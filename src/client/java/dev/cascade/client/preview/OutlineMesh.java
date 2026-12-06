package dev.cascade.client.preview;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;

import java.util.Collection;

/**
 * Turns a set of block positions into the edges of their combined silhouette:
 * only the outer corners and creases, never the seams between two neighbouring blocks.
 *
 * <p>Coordinates are stored relative to the origin block so they stay precise as floats.
 * Each edge also stores its distance from the origin, which drives the reveal and color-flow animation.
 */
public final class OutlineMesh {
	/** Per edge: x0,y0,z0, x1,y1,z1, distance-from-origin. */
	public static final int STRIDE = 7;

	public final float[] edges;
	public final int edgeCount;
	public final float maxDistance;
	public final int blockCount;

	private OutlineMesh(float[] edges, int edgeCount, float maxDistance, int blockCount) {
		this.edges = edges;
		this.edgeCount = edgeCount;
		this.maxDistance = maxDistance;
		this.blockCount = blockCount;
	}

	public static OutlineMesh build(BlockPos origin, Collection<BlockPos> blocks) {
		LongSet filled = new LongOpenHashSet(blocks.size() * 2);
		for (BlockPos p : blocks) filled.add(BlockPos.asLong(p.getX(), p.getY(), p.getZ()));

		// An edge is identified by its lowest corner + axis. Every block contributes its 12 edges;
		// the set removes duplicates shared between neighbours.
		LongSet seen = new LongOpenHashSet(blocks.size() * 8);
		float[] out = new float[blocks.size() * 12 * STRIDE];
		int count = 0;
		float maxDist = 0;

		for (BlockPos p : blocks) {
			int bx = p.getX(), by = p.getY(), bz = p.getZ();
			for (int axis = 0; axis < 3; axis++) {
				for (int a = 0; a <= 1; a++) {
					for (int b = 0; b <= 1; b++) {
						// Corner where the edge starts, in world block coordinates.
						int cx = bx, cy = by, cz = bz;
						switch (axis) {
							case 0 -> { cy += a; cz += b; }
							case 1 -> { cx += a; cz += b; }
							default -> { cx += a; cy += b; }
						}
						long key = BlockPos.asLong(cx, cy, cz) * 3 + axis;
						if (!seen.add(key)) continue;
						if (!isVisible(filled, axis, cx, cy, cz)) continue;

						float x0 = cx - origin.getX(), y0 = cy - origin.getY(), z0 = cz - origin.getZ();
						float x1 = x0 + (axis == 0 ? 1 : 0);
						float y1 = y0 + (axis == 1 ? 1 : 0);
						float z1 = z0 + (axis == 2 ? 1 : 0);
						float mx = (x0 + x1) * 0.5f - 0.5f, my = (y0 + y1) * 0.5f - 0.5f, mz = (z0 + z1) * 0.5f - 0.5f;
						float dist = (float) Math.sqrt(mx * mx + my * my + mz * mz);
						maxDist = Math.max(maxDist, dist);

						int i = count * STRIDE;
						out[i] = x0; out[i + 1] = y0; out[i + 2] = z0;
						out[i + 3] = x1; out[i + 4] = y1; out[i + 5] = z1;
						out[i + 6] = dist;
						count++;
					}
				}
			}
		}
		return new OutlineMesh(out, count, maxDist, blocks.size());
	}

	/**
	 * Looks at the 4 blocks around an edge. It's part of the silhouette unless those blocks form
	 * a flat surface (2 side-by-side) or fully surround it (4).
	 */
	private static boolean isVisible(LongSet filled, int axis, int cx, int cy, int cz) {
		// The four cells sharing this edge, offset by -1/0 on the two axes perpendicular to it.
		boolean c00, c10, c01, c11;
		switch (axis) {
			case 0 -> {
				c00 = filled.contains(BlockPos.asLong(cx, cy - 1, cz - 1));
				c10 = filled.contains(BlockPos.asLong(cx, cy, cz - 1));
				c01 = filled.contains(BlockPos.asLong(cx, cy - 1, cz));
				c11 = filled.contains(BlockPos.asLong(cx, cy, cz));
			}
			case 1 -> {
				c00 = filled.contains(BlockPos.asLong(cx - 1, cy, cz - 1));
				c10 = filled.contains(BlockPos.asLong(cx, cy, cz - 1));
				c01 = filled.contains(BlockPos.asLong(cx - 1, cy, cz));
				c11 = filled.contains(BlockPos.asLong(cx, cy, cz));
			}
			default -> {
				c00 = filled.contains(BlockPos.asLong(cx - 1, cy - 1, cz));
				c10 = filled.contains(BlockPos.asLong(cx, cy - 1, cz));
				c01 = filled.contains(BlockPos.asLong(cx - 1, cy, cz));
				c11 = filled.contains(BlockPos.asLong(cx, cy, cz));
			}
		}
		int n = (c00 ? 1 : 0) + (c10 ? 1 : 0) + (c01 ? 1 : 0) + (c11 ? 1 : 0);
		if (n == 1 || n == 3) return true;          // convex or concave corner
		if (n == 2) return c00 == c11;              // diagonal pair = two touching corners
		return false;                                // 0 (impossible here) or 4 (interior)
	}
}
