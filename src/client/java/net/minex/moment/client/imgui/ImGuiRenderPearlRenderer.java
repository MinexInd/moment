package net.minex.moment.client.imgui;

//? if >=26.4 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import imgui.ImDrawData;
import imgui.ImFontAtlas;
import imgui.ImGui;
import imgui.ImVec4;
import imgui.type.ImInt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;
import net.minex.moment.client.compat.VersionCompat;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Optional;

final class ImGuiRenderPearlRenderer {
	private static final Identifier PIPELINE_ID = Identifier.fromNamespaceAndPath("moment", "imgui");
	private static final Identifier VERT_ID = Identifier.fromNamespaceAndPath("moment", "core/imgui");
	private static final Identifier FRAG_ID = Identifier.fromNamespaceAndPath("moment", "core/imgui");
	private static final long FONT_TEX_ID = 1L;
	private static final int PROJ_BYTES = 64;
	private static final int MIN_VERTEX_BYTES = 64 * 1024;
	private static final int MIN_INDEX_BYTES = 32 * 1024;

	private static final String VERT_GLSL = """
			#version 330
			#extension GL_ARB_separate_shader_objects : require

			layout(std140) uniform ImGuiProj {
			    mat4 ProjMat;
			};

			layout(location = 0) in vec2 Position;
			layout(location = 1) in vec2 UV0;
			layout(location = 2) in vec4 Color;

			layout(location = 0) out vec2 texCoord0;
			layout(location = 1) out vec4 vertexColor;

			void main() {
			    gl_Position = ProjMat * vec4(Position, 0.0, 1.0);
			    texCoord0 = UV0;
			    vertexColor = Color;
			}
			""";

	private static final String FRAG_GLSL = """
			#version 330
			#extension GL_ARB_separate_shader_objects : require

			uniform sampler2D Sampler0;

			layout(location = 0) in vec2 texCoord0;
			layout(location = 1) in vec4 vertexColor;

			layout(location = 0) out vec4 fragColor;

			void main() {
			    fragColor = vertexColor * texture(Sampler0, texCoord0);
			}
			""";

	private CompiledRenderPipeline compiledPipeline;
	private GpuTexture fontTexture;
	private GpuTextureView fontView;
	private GpuSampler fontSampler;
	private GpuBuffer projBuffer;
	private GpuBuffer vertexBuffer;
	private GpuBuffer indexBuffer;
	private int vertexCapacity;
	private int indexCapacity;
	private ByteBuffer projScratch;
	private final ImVec4 clipRect = new ImVec4();

	void init() {
		GpuDevice device = RenderSystem.getDevice();
		BindGroupLayout layout = BindGroupLayout.builder()
				.withUniform("ImGuiProj", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
				.withUniform("Sampler0", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
				.build();
		VertexFormat vertexFormat = VertexFormat.builder(0)
				.addAttribute("Position", GpuFormat.RG32_FLOAT)
				.addAttribute("UV0", GpuFormat.RG32_FLOAT)
				.addAttribute("Color", GpuFormat.RGBA8_UNORM)
				.build();
		RenderPipeline pipeline = RenderPipeline.builder()
				.withLocation(PIPELINE_ID)
				.withVertexShader(VERT_ID)
				.withFragmentShader(FRAG_ID)
				.withBindGroupLayout(layout)
				.withVertexBinding(0, vertexFormat)
				.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
				.withCull(false)
				.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
				.build();
		ShaderSource shaderSource = new ShaderSource() {
			@Override
			public String getShader(Identifier id, ShaderType type) {
				if (type == ShaderType.VERTEX) {
					return VERT_GLSL;
				}
				if (type == ShaderType.FRAGMENT) {
					return FRAG_GLSL;
				}
				return null;
			}

			@Override
			public CachedIncludeSource getInclude(Identifier id) {
				return null;
			}

			@Override
			public void close() {
			}
		};
		this.compiledPipeline = RenderSystem.getPipelineBuilder()
				.compilePipeline(pipeline, RenderPassLayouts.COLOR_ONLY.subpass(0), shaderSource)
				.finishCompile();
		this.fontSampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		this.projBuffer = device.createBuffer(() -> "moment-imgui-proj",
				GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, PROJ_BYTES);
		this.projScratch = MemoryUtil.memAlloc(PROJ_BYTES);
		uploadFontAtlas(device);
	}

	private void uploadFontAtlas(GpuDevice device) {
		ImFontAtlas atlas = ImGui.getIO().getFonts();
		ImInt width = new ImInt();
		ImInt height = new ImInt();
		ByteBuffer pixels = atlas.getTexDataAsRGBA32(width, height);
		int texW = width.get();
		int texH = height.get();
		this.fontTexture = device.createTexture("moment-imgui-font",
				GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, texW, texH, 1, 1);
		this.fontView = device.createTextureView(this.fontTexture);
		CommandEncoder encoder = device.createCommandEncoder();
		encoder.writeToTexture(this.fontTexture, pixels, 0, 0, 0, 0, texW, texH);
		atlas.setTexID(FONT_TEX_ID);
	}

	void renderDrawData(Minecraft client, ImDrawData drawData) {
		if (drawData == null || compiledPipeline == null || fontView == null) {
			return;
		}
		int cmdLists = drawData.getCmdListsCount();
		if (cmdLists <= 0) {
			return;
		}
		float fbW = drawData.getDisplaySizeX() * drawData.getFramebufferScaleX();
		float fbH = drawData.getDisplaySizeY() * drawData.getFramebufferScaleY();
		if (fbW <= 0.0f || fbH <= 0.0f) {
			return;
		}
		RenderTarget target = VersionCompat.mainRenderTarget(client);
		if (target == null || target.getColorTextureView() == null || target.getColorTexture() == null
				|| target.getColorTexture().isClosed()) {
			return;
		}
		int targetW = target.getColorTexture().getWidth(0);
		int targetH = target.getColorTexture().getHeight(0);
		if (targetW <= 0 || targetH <= 0) {
			return;
		}

		int vtxElemSize = ImDrawData.sizeOfImDrawVert();
		int idxElemSize = ImDrawData.sizeOfImDrawIdx();
		int totalVtxBytes = 0;
		int totalIdxBytes = 0;
		for (int i = 0; i < cmdLists; i++) {
			totalVtxBytes += drawData.getCmdListVtxBufferSize(i) * vtxElemSize;
			totalIdxBytes += drawData.getCmdListIdxBufferSize(i) * idxElemSize;
		}
		if (totalVtxBytes <= 0 || totalIdxBytes <= 0) {
			return;
		}

		GpuDevice device = RenderSystem.getDevice();
		ensureBuffers(device, totalVtxBytes, totalIdxBytes);
		CommandEncoder encoder = device.createCommandEncoder();

		float left = drawData.getDisplayPosX();
		float right = left + drawData.getDisplaySizeX();
		float top = drawData.getDisplayPosY();
		float bottom = top + drawData.getDisplaySizeY();
		writeOrtho(left, right, bottom, top);
		encoder.writeToBuffer(projBuffer.slice(0L, PROJ_BYTES), projScratch);

		int vtxOffsetBytes = 0;
		int idxOffsetBytes = 0;
		for (int i = 0; i < cmdLists; i++) {
			ByteBuffer vtxData = drawData.getCmdListVtxBufferData(i);
			if (vtxData != null && vtxData.remaining() > 0) {
				int vtxLen = vtxData.remaining();
				encoder.writeToBuffer(vertexBuffer.slice(vtxOffsetBytes, vtxLen), vtxData);
				vtxOffsetBytes += vtxLen;
			}
			// imgui-java reuses one static ByteBuffer for vertex and index reads.
			ByteBuffer idxData = drawData.getCmdListIdxBufferData(i);
			if (idxData != null && idxData.remaining() > 0) {
				int idxLen = idxData.remaining();
				encoder.writeToBuffer(indexBuffer.slice(idxOffsetBytes, idxLen), idxData);
				idxOffsetBytes += idxLen;
			}
		}

		IndexType indexType = idxElemSize == 2 ? IndexType.SHORT : IndexType.INT;
		float clipOffX = drawData.getDisplayPosX();
		float clipOffY = drawData.getDisplayPosY();
		float clipScaleX = drawData.getFramebufferScaleX();
		float clipScaleY = drawData.getFramebufferScaleY();

		try (RenderPass pass = encoder.createRenderPass(() -> "moment-imgui",
				RenderPassLayouts.COLOR_ONLY, target.getColorTextureView(), Optional.empty())) {
			pass.setPipeline(compiledPipeline);
			pass.setUniform("ImGuiProj", projBuffer);
			pass.setUniform("Sampler0", fontView, fontSampler);
			pass.setVertexBuffer(0, vertexBuffer.slice(0L, totalVtxBytes));
			pass.setIndexBuffer(indexBuffer, indexType);

			int baseVertex = 0;
			int baseIndex = 0;
			for (int i = 0; i < cmdLists; i++) {
				int cmdCount = drawData.getCmdListCmdBufferSize(i);
				for (int j = 0; j < cmdCount; j++) {
					int elemCount = drawData.getCmdListCmdBufferElemCount(i, j);
					if (elemCount <= 0) {
						continue;
					}
					drawData.getCmdListCmdBufferClipRect(clipRect, i, j);
					int clipMinX = Math.max(0, (int) ((clipRect.x - clipOffX) * clipScaleX));
					int clipMinY = Math.max(0, (int) ((clipRect.y - clipOffY) * clipScaleY));
					int clipMaxX = Math.min(targetW, (int) ((clipRect.z - clipOffX) * clipScaleX));
					int clipMaxY = Math.min(targetH, (int) ((clipRect.w - clipOffY) * clipScaleY));
					if (clipMaxX <= clipMinX || clipMaxY <= clipMinY) {
						continue;
					}
					// RenderPearl uses bottom-left scissor coordinates on both OpenGL and Vulkan.
					pass.enableScissor(clipMinX, targetH - clipMaxY, clipMaxX - clipMinX, clipMaxY - clipMinY);
					int idxOffset = baseIndex + drawData.getCmdListCmdBufferIdxOffset(i, j);
					int vtxOffset = baseVertex + drawData.getCmdListCmdBufferVtxOffset(i, j);
					pass.drawIndexed(elemCount, 1, idxOffset, vtxOffset, 0);
				}
				baseVertex += drawData.getCmdListVtxBufferSize(i);
				baseIndex += drawData.getCmdListIdxBufferSize(i);
			}
		}
	}

	private void ensureBuffers(GpuDevice device, int neededVtx, int neededIdx) {
		if (vertexBuffer == null || vertexCapacity < neededVtx) {
			if (vertexBuffer != null) {
				vertexBuffer.close();
			}
			vertexCapacity = Math.max(MIN_VERTEX_BYTES, Math.max(vertexCapacity * 2, neededVtx));
			vertexBuffer = device.createBuffer(() -> "moment-imgui-vtx",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, vertexCapacity);
		}
		if (indexBuffer == null || indexCapacity < neededIdx) {
			if (indexBuffer != null) {
				indexBuffer.close();
			}
			indexCapacity = Math.max(MIN_INDEX_BYTES, Math.max(indexCapacity * 2, neededIdx));
			indexBuffer = device.createBuffer(() -> "moment-imgui-idx",
					GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, indexCapacity);
		}
	}

	private void writeOrtho(float l, float r, float b, float t) {
		projScratch.clear();
		projScratch.putFloat(2.0f / (r - l)).putFloat(0.0f).putFloat(0.0f).putFloat(0.0f);
		projScratch.putFloat(0.0f).putFloat(2.0f / (t - b)).putFloat(0.0f).putFloat(0.0f);
		projScratch.putFloat(0.0f).putFloat(0.0f).putFloat(0.5f).putFloat(0.0f);
		projScratch.putFloat((r + l) / (l - r)).putFloat((t + b) / (b - t)).putFloat(0.5f).putFloat(1.0f);
		projScratch.flip();
	}

	void shutdown() {
		if (vertexBuffer != null) {
			vertexBuffer.close();
			vertexBuffer = null;
		}
		if (indexBuffer != null) {
			indexBuffer.close();
			indexBuffer = null;
		}
		if (projBuffer != null) {
			projBuffer.close();
			projBuffer = null;
		}
		if (fontView != null) {
			fontView.close();
			fontView = null;
		}
		if (fontTexture != null) {
			fontTexture.close();
			fontTexture = null;
		}
		if (projScratch != null) {
			MemoryUtil.memFree(projScratch);
			projScratch = null;
		}
		compiledPipeline = null;
		fontSampler = null;
	}
}*/
//? } else if >=26.3 {
/*import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import imgui.ImDrawData;
import imgui.ImFontAtlas;
import imgui.ImGui;
import imgui.ImVec4;
import imgui.type.ImInt;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minex.moment.client.compat.VersionCompat;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Optional;

final class ImGuiRenderPearlRenderer {
	private static final Identifier PIPELINE_ID = Identifier.fromNamespaceAndPath("moment", "imgui");
	private static final Identifier VERT_ID = Identifier.fromNamespaceAndPath("moment", "core/imgui");
	private static final Identifier FRAG_ID = Identifier.fromNamespaceAndPath("moment", "core/imgui");
	private static final long FONT_TEX_ID = 1L;
	private static final int PROJ_BYTES = 64;
	private static final int MIN_VERTEX_BYTES = 64 * 1024;
	private static final int MIN_INDEX_BYTES = 32 * 1024;

	private static final String VERT_GLSL = """
			#version 330
			#extension GL_ARB_separate_shader_objects : require

			layout(std140) uniform ImGuiProj {
			    mat4 ProjMat;
			};

			layout(location = 0) in vec2 Position;
			layout(location = 1) in vec2 UV0;
			layout(location = 2) in vec4 Color;

			layout(location = 0) out vec2 texCoord0;
			layout(location = 1) out vec4 vertexColor;

			void main() {
			    gl_Position = ProjMat * vec4(Position, 0.0, 1.0);
			    texCoord0 = UV0;
			    vertexColor = Color;
			}
			""";

	private static final String FRAG_GLSL = """
			#version 330
			#extension GL_ARB_separate_shader_objects : require

			uniform sampler2D Sampler0;

			layout(location = 0) in vec2 texCoord0;
			layout(location = 1) in vec4 vertexColor;

			layout(location = 0) out vec4 fragColor;

			void main() {
			    fragColor = vertexColor * texture(Sampler0, texCoord0);
			}
			""";

	private CompiledRenderPipeline compiledPipeline;
	private GpuTexture fontTexture;
	private GpuTextureView fontView;
	private GpuSampler fontSampler;
	private GpuBuffer projBuffer;
	private GpuBuffer vertexBuffer;
	private GpuBuffer indexBuffer;
	private int vertexCapacity;
	private int indexCapacity;
	private ByteBuffer projScratch;
	private final ImVec4 clipRect = new ImVec4();

	void init() {
		GpuDevice device = RenderSystem.getDevice();
		BindGroupLayout layout = BindGroupLayout.builder()
				.withUniform("ImGuiProj", com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER)
				.withUniform("Sampler0", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
				.build();
		VertexFormat vertexFormat = VertexFormat.builder(0)
				.addAttribute("Position", GpuFormat.RG32_FLOAT)
				.addAttribute("UV0", GpuFormat.RG32_FLOAT)
				.addAttribute("Color", GpuFormat.RGBA8_UNORM)
				.build();
		RenderPipeline pipeline = RenderPipeline.builder()
				.withLocation(PIPELINE_ID)
				.withVertexShader(VERT_ID)
				.withFragmentShader(FRAG_ID)
				.withBindGroupLayout(layout)
				.withVertexBinding(0, vertexFormat)
				.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
				.withCull(false)
				.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
				.build();
		ShaderSource shaderSource = new ShaderSource() {
			@Override
			public String getShader(Identifier id, ShaderType type) {
				if (type == ShaderType.VERTEX) {
					return VERT_GLSL;
				}
				if (type == ShaderType.FRAGMENT) {
					return FRAG_GLSL;
				}
				return null;
			}

			@Override
			public CachedIncludeSource getInclude(Identifier id) {
				return null;
			}

			@Override
			public void close() {
			}
		};
		this.compiledPipeline = device.compilePipeline(pipeline, shaderSource, Runnable::run)
				.join()
				.finishCompile();
		this.fontSampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		this.projBuffer = device.createBuffer(() -> "moment-imgui-proj",
				GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, PROJ_BYTES);
		this.projScratch = MemoryUtil.memAlloc(PROJ_BYTES);
		uploadFontAtlas(device);
	}

	private void uploadFontAtlas(GpuDevice device) {
		ImFontAtlas atlas = ImGui.getIO().getFonts();
		ImInt width = new ImInt();
		ImInt height = new ImInt();
		ByteBuffer pixels = atlas.getTexDataAsRGBA32(width, height);
		int texW = width.get();
		int texH = height.get();
		this.fontTexture = device.createTexture("moment-imgui-font",
				GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, texW, texH, 1, 1);
		this.fontView = device.createTextureView(this.fontTexture);
		CommandEncoder encoder = device.createCommandEncoder();
		encoder.writeToTexture(this.fontTexture, pixels, 0, 0, 0, 0, texW, texH);
		atlas.setTexID(FONT_TEX_ID);
	}

	void renderDrawData(Minecraft client, ImDrawData drawData) {
		if (drawData == null || compiledPipeline == null || fontView == null) {
			return;
		}
		int cmdLists = drawData.getCmdListsCount();
		if (cmdLists <= 0) {
			return;
		}
		float fbW = drawData.getDisplaySizeX() * drawData.getFramebufferScaleX();
		float fbH = drawData.getDisplaySizeY() * drawData.getFramebufferScaleY();
		if (fbW <= 0.0f || fbH <= 0.0f) {
			return;
		}
		RenderTarget target = VersionCompat.mainRenderTarget(client);
		if (target == null || target.getColorTextureView() == null || target.getColorTexture() == null
				|| target.getColorTexture().isClosed()) {
			return;
		}
		int targetW = target.getColorTexture().getWidth(0);
		int targetH = target.getColorTexture().getHeight(0);
		if (targetW <= 0 || targetH <= 0) {
			return;
		}

		int vtxElemSize = ImDrawData.sizeOfImDrawVert();
		int idxElemSize = ImDrawData.sizeOfImDrawIdx();
		int totalVtxBytes = 0;
		int totalIdxBytes = 0;
		for (int i = 0; i < cmdLists; i++) {
			totalVtxBytes += drawData.getCmdListVtxBufferSize(i) * vtxElemSize;
			totalIdxBytes += drawData.getCmdListIdxBufferSize(i) * idxElemSize;
		}
		if (totalVtxBytes <= 0 || totalIdxBytes <= 0) {
			return;
		}

		GpuDevice device = RenderSystem.getDevice();
		ensureBuffers(device, totalVtxBytes, totalIdxBytes);
		CommandEncoder encoder = device.createCommandEncoder();

		float left = drawData.getDisplayPosX();
		float right = left + drawData.getDisplaySizeX();
		float top = drawData.getDisplayPosY();
		float bottom = top + drawData.getDisplaySizeY();
		writeOrtho(left, right, bottom, top);
		encoder.writeToBuffer(projBuffer.slice(0L, PROJ_BYTES), projScratch);

		int vtxOffsetBytes = 0;
		int idxOffsetBytes = 0;
		for (int i = 0; i < cmdLists; i++) {
			ByteBuffer vtxData = drawData.getCmdListVtxBufferData(i);
			if (vtxData != null && vtxData.remaining() > 0) {
				int vtxLen = vtxData.remaining();
				encoder.writeToBuffer(vertexBuffer.slice(vtxOffsetBytes, vtxLen), vtxData);
				vtxOffsetBytes += vtxLen;
			}
			// imgui-java reuses one static ByteBuffer for vertex and index reads.
			ByteBuffer idxData = drawData.getCmdListIdxBufferData(i);
			if (idxData != null && idxData.remaining() > 0) {
				int idxLen = idxData.remaining();
				encoder.writeToBuffer(indexBuffer.slice(idxOffsetBytes, idxLen), idxData);
				idxOffsetBytes += idxLen;
			}
		}

		IndexType indexType = idxElemSize == 2 ? IndexType.SHORT : IndexType.INT;
		float clipOffX = drawData.getDisplayPosX();
		float clipOffY = drawData.getDisplayPosY();
		float clipScaleX = drawData.getFramebufferScaleX();
		float clipScaleY = drawData.getFramebufferScaleY();

		try (RenderPass pass = encoder.createRenderPass(() -> "moment-imgui",
				target.getColorTextureView(), Optional.empty())) {
			pass.setPipeline(compiledPipeline);
			pass.setUniform("ImGuiProj", projBuffer);
			pass.setUniform("Sampler0", fontView, fontSampler);
			pass.setVertexBuffer(0, vertexBuffer.slice(0L, totalVtxBytes));
			pass.setIndexBuffer(indexBuffer, indexType);

			int baseVertex = 0;
			int baseIndex = 0;
			for (int i = 0; i < cmdLists; i++) {
				int cmdCount = drawData.getCmdListCmdBufferSize(i);
				for (int j = 0; j < cmdCount; j++) {
					int elemCount = drawData.getCmdListCmdBufferElemCount(i, j);
					if (elemCount <= 0) {
						continue;
					}
					drawData.getCmdListCmdBufferClipRect(clipRect, i, j);
					int clipMinX = Math.max(0, (int) ((clipRect.x - clipOffX) * clipScaleX));
					int clipMinY = Math.max(0, (int) ((clipRect.y - clipOffY) * clipScaleY));
					int clipMaxX = Math.min(targetW, (int) ((clipRect.z - clipOffX) * clipScaleX));
					int clipMaxY = Math.min(targetH, (int) ((clipRect.w - clipOffY) * clipScaleY));
					if (clipMaxX <= clipMinX || clipMaxY <= clipMinY) {
						continue;
					}
					pass.enableScissor(clipMinX, targetH - clipMaxY, clipMaxX - clipMinX, clipMaxY - clipMinY);
					int idxOffset = baseIndex + drawData.getCmdListCmdBufferIdxOffset(i, j);
					int vtxOffset = baseVertex + drawData.getCmdListCmdBufferVtxOffset(i, j);
					pass.drawIndexed(elemCount, 1, idxOffset, vtxOffset, 0);
				}
				baseVertex += drawData.getCmdListVtxBufferSize(i);
				baseIndex += drawData.getCmdListIdxBufferSize(i);
			}
		}
	}

	private void ensureBuffers(GpuDevice device, int neededVtx, int neededIdx) {
		if (vertexBuffer == null || vertexCapacity < neededVtx) {
			if (vertexBuffer != null) {
				vertexBuffer.close();
			}
			vertexCapacity = Math.max(MIN_VERTEX_BYTES, Math.max(vertexCapacity * 2, neededVtx));
			vertexBuffer = device.createBuffer(() -> "moment-imgui-vtx",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, vertexCapacity);
		}
		if (indexBuffer == null || indexCapacity < neededIdx) {
			if (indexBuffer != null) {
				indexBuffer.close();
			}
			indexCapacity = Math.max(MIN_INDEX_BYTES, Math.max(indexCapacity * 2, neededIdx));
			indexBuffer = device.createBuffer(() -> "moment-imgui-idx",
					GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, indexCapacity);
		}
	}

	private void writeOrtho(float l, float r, float b, float t) {
		projScratch.clear();
		projScratch.putFloat(2.0f / (r - l)).putFloat(0.0f).putFloat(0.0f).putFloat(0.0f);
		projScratch.putFloat(0.0f).putFloat(2.0f / (t - b)).putFloat(0.0f).putFloat(0.0f);
		projScratch.putFloat(0.0f).putFloat(0.0f).putFloat(0.5f).putFloat(0.0f);
		projScratch.putFloat((r + l) / (l - r)).putFloat((t + b) / (b - t)).putFloat(0.5f).putFloat(1.0f);
		projScratch.flip();
	}

	void shutdown() {
		if (vertexBuffer != null) {
			vertexBuffer.close();
			vertexBuffer = null;
		}
		if (indexBuffer != null) {
			indexBuffer.close();
			indexBuffer = null;
		}
		if (projBuffer != null) {
			projBuffer.close();
			projBuffer = null;
		}
		if (fontView != null) {
			fontView.close();
			fontView = null;
		}
		if (fontTexture != null) {
			fontTexture.close();
			fontTexture = null;
		}
		if (projScratch != null) {
			MemoryUtil.memFree(projScratch);
			projScratch = null;
		}
		compiledPipeline = null;
		fontSampler = null;
	}
}*/
//? }
