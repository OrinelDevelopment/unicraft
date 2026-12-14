package com.orinel.unicraft.client

import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.pipeline.*
import net.minecraft.client.renderer.BindGroupLayouts
import net.minecraft.client.renderer.oit.OitStage
import net.minecraft.client.renderer.pipeline.RenderPipelines
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.resources.Identifier

internal object PanelMaterial {
    private val shader = Identifier.fromNamespaceAndPath("unicraft", "core/window")
    private val pipelines = mutableMapOf<OitStage?, RenderPipeline>()

    @Synchronized
    private fun pipeline(stage: OitStage?) = pipelines.getOrPut(stage) {
        val builder = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexShader(shader).withFragmentShader(shader)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS).withCull(false)
        RenderPipelines.finishDynamicPipeline(builder,"unicraft_window",true,stage) {
            it.withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,true))
        }
    }

    fun create(id: Identifier): RenderType = RenderType.create("unicraft_window",
        RenderSetup.builder(::pipeline).withTexture("Sampler0",id).sortOnUpload().createRenderSetup())
}
