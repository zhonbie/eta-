package io.github.mangi.eta.agent.imagegen.comfyui

import io.github.mangi.eta.data.model.ComfyUiWorkflow
import io.github.mangi.eta.data.model.ComfyUiWorkflowBindings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ComfyUiWorkflowTest {

    private val workflowJson = """
        {
          "3": {"class_type": "KSampler", "inputs": {"seed": 42, "steps": 20}},
          "4": {"class_type": "CheckpointLoaderSimple", "inputs": {"ckpt_name": "model.safetensors"}},
          "5": {"class_type": "EmptyLatentImage", "inputs": {"width": 512, "height": 512, "batch_size": 1}},
          "6": {"class_type": "CLIPTextEncode", "inputs": {"text": "a cat"}, "_meta": {"title": "Positive"}},
          "7": {"class_type": "CLIPTextEncode", "inputs": {"text": "blurry"}, "_meta": {"title": "Negative"}},
          "9": {"class_type": "SaveImage", "inputs": {"filename_prefix": "out"}},
          "10": {"class_type": "LoadImage", "inputs": {"image": "input.png"}}
        }
    """.trimIndent()

    @Test
    fun detectBindingsFindsCommonNodes() {
        val bindings = ComfyUiWorkflowEngine.detectBindings(workflowJson)
        assertEquals("6.text", bindings.positivePrompt)
        assertEquals("7.text", bindings.negativePrompt)
        assertEquals("3.seed", bindings.seed)
        assertEquals("5.width", bindings.width)
        assertEquals("5.height", bindings.height)
        assertEquals("5.batch_size", bindings.batchSize)
        assertEquals("10.image", bindings.referenceImage)
    }

    @Test
    fun applyWritesParamsIntoWorkflowCopy() {
        val workflow = ComfyUiWorkflow(
            id = "wf1",
            name = "测试",
            workflowJson = workflowJson,
            bindings = ComfyUiWorkflowEngine.detectBindings(workflowJson),
        )
        val applied = ComfyUiWorkflowEngine.apply(
            workflow,
            ComfyUiWorkflowEngine.ApplyParams(
                prompt = "a dog",
                negativePrompt = "ugly",
                seed = 123L,
                width = 1024,
                height = 768,
                count = 2,
                uploadedImageName = "ref.png",
            ),
        )
        assertEquals("a dog", applied.getJSONObject("6").getJSONObject("inputs").getString("text"))
        assertEquals("ugly", applied.getJSONObject("7").getJSONObject("inputs").getString("text"))
        assertEquals(123L, applied.getJSONObject("3").getJSONObject("inputs").getLong("seed"))
        assertEquals(1024, applied.getJSONObject("5").getJSONObject("inputs").getInt("width"))
        assertEquals(768, applied.getJSONObject("5").getJSONObject("inputs").getInt("height"))
        assertEquals(2, applied.getJSONObject("5").getJSONObject("inputs").getInt("batch_size"))
        assertEquals("ref.png", applied.getJSONObject("10").getJSONObject("inputs").getString("image"))
        // 原工作流不被改动
        assertTrue(workflow.workflowJson.contains("a cat"))
    }

    @Test
    fun applyFailsWhenBindingNodeMissing() {
        val workflow = ComfyUiWorkflow(
            id = "wf1",
            name = "测试",
            workflowJson = workflowJson,
            bindings = ComfyUiWorkflowBindings(positivePrompt = "99.text"),
        )
        assertThrows(ComfyUiWorkflowEngine.WorkflowException::class.java) {
            ComfyUiWorkflowEngine.apply(
                workflow,
                ComfyUiWorkflowEngine.ApplyParams(prompt = "x"),
            )
        }
    }

    @Test
    fun parseRejectsNonApiFormat() {
        assertThrows(ComfyUiWorkflowEngine.WorkflowException::class.java) {
            ComfyUiWorkflowEngine.parse("""{"nodes": [], "links": []}""")
        }
        assertThrows(ComfyUiWorkflowEngine.WorkflowException::class.java) {
            ComfyUiWorkflowEngine.parse("not json")
        }
    }

    @Test
    fun applyRejectsBindingToMissingInputOnExistingNode() {
        val workflow = ComfyUiWorkflow(
            id = "wf1",
            name = "测试",
            workflowJson = workflowJson,
            bindings = ComfyUiWorkflowBindings(positivePrompt = "6.typo"),
        )
        assertThrows(ComfyUiWorkflowEngine.WorkflowException::class.java) {
            ComfyUiWorkflowEngine.apply(workflow, ComfyUiWorkflowEngine.ApplyParams(prompt = "x"))
        }
    }

    @Test
    fun explicitSingleImageOverridesWorkflowBatchSize() {
        val template = workflowJson.replace("\"batch_size\": 1", "\"batch_size\": 4")
        val workflow = ComfyUiWorkflow(
            id = "wf1",
            name = "测试",
            workflowJson = template,
            bindings = ComfyUiWorkflowEngine.detectBindings(template),
        )
        val applied = ComfyUiWorkflowEngine.apply(
            workflow,
            ComfyUiWorkflowEngine.ApplyParams(prompt = "x", count = 1),
        )
        assertEquals(1, applied.getJSONObject("5").getJSONObject("inputs").getInt("batch_size"))
    }

    @Test
    fun normalizeServerUrlAddsSchemeAndTrimsSlash() {
        assertEquals("http://192.168.1.10:8188", ComfyUiClient.normalizeServerUrl("192.168.1.10:8188/"))
        assertEquals("https://example.com", ComfyUiClient.normalizeServerUrl(" https://example.com/ "))
    }
}
