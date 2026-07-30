package net.midnight.client;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.midnight.Chunklock;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Draws translucent vertical faces on locked chunk borders (26.2 render pipeline).
 */
public final class ChunkBorderRenderer {
	private static final int RENDER_RADIUS = 6;
	/** Slab depth into the locked chunk (visual thickness). */
	private static final float THICKNESS = 0.06F;
	/**
	 * Pull the outer face off the shared chunk plane so it does not z-fight with
	 * coplanar block faces. Vanilla {@code WorldBorderRenderer} draws at exact
	 * {@code getMinX}/{@code getMaxX} with no inset (and can z-fight when aligned);
	 * a tiny locked-side inset is enough for chunk-grid borders.
	 */
	private static final float GRID_INSET = 0.001F;
	private static final float ALPHA = 0.35F;

	private static final RenderPipeline PIPELINE = RenderPipelines.register(
			RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
					.withLocation(Identifier.fromNamespaceAndPath(Chunklock.MOD_ID, "pipeline/chunk_border"))
					.build()
	);

	private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
	private static final Vector3f MODEL_OFFSET = new Vector3f();
	private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
	private static final StagedVertexBuffer STAGED_BUFFER =
			new StagedVertexBuffer(() -> "Chunklock Borders", RenderType.SMALL_BUFFER_SIZE);

	private static List<Face> faces = List.of();

	private record Face(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, float r, float g, float b, float a) {}

	private ChunkBorderRenderer() {}

	public static void register() {
		LevelExtractionEvents.END_EXTRACTION.register(ChunkBorderRenderer::extract);
		LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(ChunkBorderRenderer::draw);
	}

	public static void close() {
		STAGED_BUFFER.close();
	}

	private static void extract(LevelExtractionContext context) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			faces = List.of();
			return;
		}

		Level level = mc.level;
		ChunkPos center = mc.player.chunkPosition();
		float[] color = colorForDimension(level);
		float y0 = level.getMinY();
		float y1 = y0 + level.getHeight();

		List<Face> next = new ArrayList<>();
		for (int dx = -RENDER_RADIUS; dx <= RENDER_RADIUS; dx++) {
			for (int dz = -RENDER_RADIUS; dz <= RENDER_RADIUS; dz++) {
				ChunkPos pos = new ChunkPos(center.x() + dx, center.z() + dz);
				if (!ClientChunkLockState.isLocked(pos)) {
					continue;
				}
				addFaces(next, pos, y0, y1, color);
			}
		}
		faces = List.copyOf(next);
	}

	private static void addFaces(List<Face> out, ChunkPos pos, float y0, float y1, float[] color) {
		float x0 = pos.getMinBlockX();
		float x1 = pos.getMaxBlockX() + 1.0F;
		float z0 = pos.getMinBlockZ();
		float z1 = pos.getMaxBlockZ() + 1.0F;
		float r = color[0];
		float g = color[1];
		float b = color[2];

		if (ClientChunkLockState.isUnlocked(new ChunkPos(pos.x() - 1, pos.z()))) {
			float x = x0 + GRID_INSET;
			out.add(new Face(x, y0, z0, x + THICKNESS, y1, z1, r, g, b, ALPHA));
		}
		if (ClientChunkLockState.isUnlocked(new ChunkPos(pos.x() + 1, pos.z()))) {
			float x = x1 - GRID_INSET;
			out.add(new Face(x - THICKNESS, y0, z0, x, y1, z1, r, g, b, ALPHA));
		}
		if (ClientChunkLockState.isUnlocked(new ChunkPos(pos.x(), pos.z() - 1))) {
			float z = z0 + GRID_INSET;
			out.add(new Face(x0, y0, z, x1, y1, z + THICKNESS, r, g, b, ALPHA));
		}
		if (ClientChunkLockState.isUnlocked(new ChunkPos(pos.x(), pos.z() + 1))) {
			float z = z1 - GRID_INSET;
			out.add(new Face(x0, y0, z - THICKNESS, x1, y1, z, r, g, b, ALPHA));
		}
	}

	private static void draw(LevelRenderContext context) {
		if (faces.isEmpty()) {
			return;
		}

		VertexFormat formatBinding = PIPELINE.getVertexFormatBinding(0);
		if (formatBinding == null) {
			return;
		}

		PrimitiveTopology primitive = PIPELINE.getPrimitiveTopology();
		StagedVertexBuffer.Draw draw = STAGED_BUFFER.appendDraw(
				formatBinding,
				primitive,
				primitive == PrimitiveTopology.QUADS ? RenderSystem.getProjectionType().vertexSorting() : null
		);

		PoseStack matrices = context.poseStack();
		Vec3 camera = context.levelState().cameraRenderState.pos;
		matrices.pushPose();
		matrices.translate(-camera.x, -camera.y, -camera.z);
		VertexConsumer builder = STAGED_BUFFER.getVertexBuilder(draw);
		Matrix4fc pose = matrices.last().pose();
		for (Face face : faces) {
			renderFilledBox(pose, builder, face.minX, face.minY, face.minZ, face.maxX, face.maxY, face.maxZ, face.r, face.g, face.b, face.a);
		}
		matrices.popPose();

		STAGED_BUFFER.upload();
		StagedVertexBuffer.ExecuteInfo info = STAGED_BUFFER.getExecuteInfo(draw);
		if (info != null) {
			execute(Minecraft.getInstance(), info, PIPELINE);
		}
		STAGED_BUFFER.endFrame();
	}

	private static void renderFilledBox(
			Matrix4fc matrix,
			VertexConsumer buffer,
			float minX,
			float minY,
			float minZ,
			float maxX,
			float maxY,
			float maxZ,
			float red,
			float green,
			float blue,
			float alpha
	) {
		buffer.addVertex(matrix, minX, minY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, minY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, maxY, maxZ).setColor(red, green, blue, alpha);

		buffer.addVertex(matrix, maxX, minY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, minY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, maxY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, maxY, minZ).setColor(red, green, blue, alpha);

		buffer.addVertex(matrix, minX, minY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, minY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, maxY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, maxY, minZ).setColor(red, green, blue, alpha);

		buffer.addVertex(matrix, maxX, minY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, minY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, maxY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(red, green, blue, alpha);

		buffer.addVertex(matrix, minX, maxY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, maxY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, maxY, minZ).setColor(red, green, blue, alpha);

		buffer.addVertex(matrix, minX, minY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, minY, minZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, maxX, minY, maxZ).setColor(red, green, blue, alpha);
		buffer.addVertex(matrix, minX, minY, maxZ).setColor(red, green, blue, alpha);
	}

	private static void execute(Minecraft client, StagedVertexBuffer.ExecuteInfo info, RenderPipeline pipeline) {
		GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms()
				.writeTransform(RenderSystem.getModelViewMatrixCopy(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);

		RenderTarget mainTarget = client.gameRenderer.mainRenderTarget();
		GpuTextureView colorTexture = mainTarget.getColorTextureView();
		if (colorTexture == null) {
			return;
		}

		try (RenderPass renderPass = RenderSystem.getDevice()
				.createCommandEncoder()
				.createRenderPass(
						() -> Chunklock.MOD_ID + " chunk borders",
						colorTexture,
						Optional.empty(),
						mainTarget.getDepthTextureView(),
						OptionalDouble.empty()
				)) {
			renderPass.setPipeline(pipeline);
			RenderSystem.bindDefaultUniforms(renderPass);
			renderPass.setUniform("DynamicTransforms", dynamicTransforms);
			renderPass.setVertexBuffer(0, info.vertexBuffer().slice());
			renderPass.setIndexBuffer(info.indexBuffer(), info.indexType());
			renderPass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
		}
	}

	private static float[] colorForDimension(Level level) {
		var dim = level.dimension();
		if (dim == Level.NETHER) {
			return new float[]{1.0F, 0.85F, 0.2F};
		}
		if (dim == Level.END) {
			return new float[]{0.7F, 0.35F, 1.0F};
		}
		return new float[]{0.35F, 0.75F, 1.0F};
	}
}
