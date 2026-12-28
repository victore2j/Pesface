package com.pesfacestudio

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.net.Uri
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.MotionEvent
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : Activity() {
    private lateinit var renderer: FaceRenderer
    private lateinit var status: TextView
    private var selectedBin: BinContainer? = null
    private var selectedObj: ObjDocument? = null
    private var selectedBinName = "BIN não selecionado"
    private var selectedObjName = "OBJ não selecionado"
    private var selectedTextureName = "Textura não selecionada"
    private var currentUvX = 0f
    private var currentUvY = 0f
    private var currentUvScale = 1f
    private var currentUvRotation = 0f
    private val textureSeekBars = mutableMapOf<String, SeekBar>()
    private var paintMode = false
    private var brushColor = Color.RED
    private var brushSize = 18f
    private var brushOpacity = 1f
    private var lastPaintX = 0f
    private var lastPaintY = 0f
    private lateinit var paintModeButton: Button

    private val binPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) openBin(uri)
    }
    private val objPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) openObj(uri)
    }
    private val texturePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) openTexture(uri)
    }
    private val saveTexturePicker = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri: Uri? ->
        if (uri != null) savePaintedTexture(uri)
    }
    private val saveObjPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) saveEditedObj(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderer = FaceRenderer()
        val gl = android.opengl.GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = android.opengl.GLSurfaceView.RENDERMODE_CONTINUOUSLY
            var lastX = 0f
            var lastY = 0f
            var pinchDistance = 0f
            setOnTouchListener { _, event ->
                if (paintMode) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            lastPaintX = event.x; lastPaintY = event.y
                            renderer.beginPaintStroke(); renderer.paintAt(event.x, event.y); true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            renderer.paintLine(lastPaintX, lastPaintY, event.x, event.y)
                            lastPaintX = event.x; lastPaintY = event.y; true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                        else -> true
                    }
                } else {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { lastX = event.x; lastY = event.y; true }
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            if (event.pointerCount >= 2) {
                                val dx = event.getX(0) - event.getX(1); val dy = event.getY(0) - event.getY(1)
                                pinchDistance = kotlin.math.sqrt(dx * dx + dy * dy)
                            }; true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (event.pointerCount >= 2) {
                                val dx = event.getX(0) - event.getX(1); val dy = event.getY(0) - event.getY(1)
                                val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                                if (pinchDistance > 0f && distance > 0f) renderer.zoomBy(distance / pinchDistance)
                                pinchDistance = distance
                            } else {
                                renderer.rotateBy(event.x - lastX, event.y - lastY)
                                lastX = event.x; lastY = event.y
                            }; true
                        }
                        MotionEvent.ACTION_POINTER_UP -> {
                            pinchDistance = 0f
                            val remaining = if (event.actionIndex == 0) 1 else 0
                            if (event.pointerCount > 1) { lastX = event.getX(remaining); lastY = event.getY(remaining) }
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pinchDistance = 0f; true }
                        else -> true
                    }
                }
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 10, 12, 8)
            setBackgroundColor(0xFF101820.toInt())
        }
        root.addView(TextView(this).apply {
            text = "PES FACE STUDIO 3D"
            textSize = 21f; gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt()); setPadding(0, 6, 0, 6)
        })
        root.addView(TextView(this).apply {
            text = "Android • PES 6 PC → PES 2014 PSP"
            gravity = Gravity.CENTER; textSize = 12f
            setTextColor(0xFFB7C8D6.toInt())
        })
        status = TextView(this).apply {
            text = "Selecione um BIN e o OBJ correspondente para analisar a malha."
            textSize = 12f; setTextColor(0xFFE6EDF3.toInt()); setPadding(2, 8, 2, 8)
        }
        root.addView(status)
        root.addView(TextView(this).apply {
            text = "CÂMERA: arraste para girar • pinça para zoom • na pintura, arraste para desenhar"
            textSize = 10f; gravity = Gravity.CENTER
            setTextColor(0xFFB7C8D6.toInt()); setPadding(2, 3, 2, 3)
        })
        root.addView(gl, LinearLayout.LayoutParams(-1, 0, 1f))
        val row = LinearLayout(this)
        row.addView(button("Abrir OBJ") { objPicker.launch(arrayOf("*/*")) })
        row.addView(button("Abrir BIN") { binPicker.launch(arrayOf("*/*")) })
        row.addView(button("Centralizar") { renderer.resetView() })
        var autoRotation = true
        row.addView(button("Alternar giro") {
            autoRotation = !autoRotation
            renderer.setAutoRotate(autoRotation)
            Toast.makeText(this, if (autoRotation) "Rotação automática ligada." else "Rotação automática desligada.", Toast.LENGTH_SHORT).show()
        })
        root.addView(row)
        val textureRow = LinearLayout(this)
        textureRow.addView(button("Abrir textura PNG") { texturePicker.launch(arrayOf("image/png")) })
        textureRow.addView(button("Remover textura") {
            renderer.clearTexture(); selectedTextureName = "Textura removida"
            status.text = "$selectedObjName\n$selectedTextureName\n$selectedBinName"
        })
        root.addView(textureRow)
        root.addView(fullButton("Abrir editor UV 2D") { showUvEditor() })
        root.addView(fullButton("Espelhar geometria 3D no eixo X") { mirrorGeometryX() })
        root.addView(fullButton("Corrigir simetria dos vértices 3D") { symmetrizeGeometryX() })
        root.addView(fullButton("Soldar emenda central da simetria") { weldCenterSeamX() })

        val paintTitle = TextView(this).apply {
            text = "PINTURA DIRETA NA FACE"
            textSize = 12f; gravity = Gravity.CENTER_VERTICAL
            setTextColor(0xFFFFFFFF.toInt()); setPadding(2, 7, 2, 0)
        }
        root.addView(paintTitle)
        val paintRow = LinearLayout(this)
        paintModeButton = button("Ativar pintura") {
            if (!paintMode && (selectedObj?.uvs?.isEmpty() != false || selectedTextureName == "Textura não selecionada" || selectedTextureName == "Textura removida")) {
                Toast.makeText(this, "Abra um OBJ com coordenadas UV e carregue uma textura PNG antes de pintar.", Toast.LENGTH_LONG).show()
                return@button
            }
            paintMode = !paintMode
            renderer.setPaintingMode(paintMode)
            paintModeButton.text = if (paintMode) "Sair da pintura" else "Ativar pintura"
            Toast.makeText(this, if (paintMode) "Toque e arraste sobre a face para pintar." else "Modo pintura desativado.", Toast.LENGTH_SHORT).show()
        }
        paintRow.addView(paintModeButton)
        paintRow.addView(button("Cor do pincel") { chooseBrushColor() })
        paintRow.addView(button("Borracha") {
            renderer.setBrush(brushColor, brushSize, brushOpacity, true)
            Toast.makeText(this, "Borracha ativada. Escolha Cor do pincel para voltar a pintar.", Toast.LENGTH_SHORT).show()
        })
        paintRow.addView(button("Desfazer") {
            if (!renderer.undoPaint()) Toast.makeText(this, "Nada para desfazer.", Toast.LENGTH_SHORT).show()
        })
        paintRow.addView(button("Refazer") {
            if (!renderer.redoPaint()) Toast.makeText(this, "Nada para refazer.", Toast.LENGTH_SHORT).show()
        })
        paintRow.addView(button("Salvar PNG") { saveTexturePicker.launch("face_pintada.png") })
        root.addView(paintRow)
        addTextureSlider(root, "Tamanho do pincel", 98, 16) { value ->
            brushSize = (value + 2).toFloat()
            renderer.setBrush(brushColor, brushSize, brushOpacity, false)
        }
        addTextureSlider(root, "Opacidade do pincel", 100, 100) { value ->
            brushOpacity = (value / 100f).coerceAtLeast(0.05f)
            renderer.setBrush(brushColor, brushSize, brushOpacity, false)
        }

        val transformTitle = TextView(this).apply {
            text = "AJUSTE DA TEXTURA (UV)"
            textSize = 12f; gravity = Gravity.CENTER_VERTICAL
            setTextColor(0xFFFFFFFF.toInt()); setPadding(2, 7, 2, 0)
        }
        root.addView(transformTitle)
        addTextureSlider(root, "Posição horizontal", 200, 100) { value ->
            renderer.setTextureTransform((value - 100) / 100f, currentUvY, currentUvScale, currentUvRotation)
            currentUvX = (value - 100) / 100f
        }
        addTextureSlider(root, "Posição vertical", 200, 100) { value ->
            renderer.setTextureTransform(currentUvX, (value - 100) / 100f, currentUvScale, currentUvRotation)
            currentUvY = (value - 100) / 100f
        }
        addTextureSlider(root, "Escala", 200, 55) { value ->
            currentUvScale = 0.25f + value / 200f * 2.75f
            renderer.setTextureTransform(currentUvX, currentUvY, currentUvScale, currentUvRotation)
        }
        addTextureSlider(root, "Rotação", 360, 180) { value ->
            currentUvRotation = (value - 180).toFloat()
            renderer.setTextureTransform(currentUvX, currentUvY, currentUvScale, currentUvRotation)
        }
        root.addView(fullButton("Redefinir ajustes da textura") {
            currentUvX = 0f; currentUvY = 0f; currentUvScale = 1f; currentUvRotation = 0f
            renderer.resetTextureTransform()
            textureSeekBars["Posição horizontal"]?.progress = 100
            textureSeekBars["Posição vertical"]?.progress = 100
            textureSeekBars["Escala"]?.progress = 55
            textureSeekBars["Rotação"]?.progress = 180
            Toast.makeText(this, "Ajustes da textura redefinidos.", Toast.LENGTH_SHORT).show()
        })
        root.addView(fullButton("Analisar BIN + OBJ (UV / triângulos)") { runAnalysis() })
        root.addView(fullButton("Sobre a análise") {
            showReport("Sobre o analisador", "O analisador procura padrões candidatos de float32/float16 e sequências de índices UInt16/UInt32. Os resultados são hipóteses e precisam ser confirmados por reconstrução visual.")
        })
        setContentView(root)
    }


    private fun mirrorGeometryX() {
        val doc = selectedObj
        if (doc == null) {
            Toast.makeText(this, "Abra um OBJ antes de espelhar a geometria.", Toast.LENGTH_LONG).show()
            return
        }
        if (doc.uvs.isEmpty()) {
            Toast.makeText(this, "Este OBJ não contém coordenadas UV.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Espelhar geometria 3D")
            .setMessage("Será adicionada uma cópia espelhada de toda a malha no eixo X, usando o centro da largura do modelo. A malha original será mantida. Isso duplica a geometria e pode sobrepor áreas que já eram completas; use preferencialmente em uma meia-face.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Espelhar") { _, _ ->
                try {
                    val mirrored = doc.withMirroredGeometryX()
                    selectedObj = mirrored
                    renderer.setMesh(ObjMesh.parse(buildObjText(mirrored)))
                    status.text = "$selectedObjName • geometria espelhada • ${mirrored.vertices.size} vértices • ${mirrored.triangles.size} triângulos\n$selectedTextureName\n$selectedBinName"
                    Toast.makeText(this, "Cópia espelhada adicionada. Exporte o OBJ para salvar.", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Falha ao espelhar: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun symmetrizeGeometryX() {
        val doc = selectedObj
        if (doc == null) {
            Toast.makeText(this, "Abra um OBJ antes de corrigir a simetria.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Corrigir simetria 3D")
            .setMessage("Procura pares de vértices próximos em lados opostos do plano central X e ajusta suas posições para ficarem simétricas. Mantém faces, índices e UVs. Vértices sem par compatível não são alterados. A operação modifica a malha atual.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Aplicar") { _, _ ->
                try {
                    val fixed = doc.withSymmetrizedGeometryX()
                    selectedObj = fixed
                    renderer.setMesh(ObjMesh.parse(buildObjText(fixed)))
                    status.text = "$selectedObjName • simetria 3D corrigida • ${fixed.vertices.size} vértices • ${fixed.triangles.size} triângulos\n$selectedTextureName\n$selectedBinName"
                    Toast.makeText(this, "Simetria dos pares de vértices atualizada. Exporte o OBJ para salvar.", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Falha ao corrigir simetria: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun weldCenterSeamX() {
        val doc = selectedObj
        if (doc == null) {
            Toast.makeText(this, "Abra um OBJ antes de soldar a emenda.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Soldar emenda central")
            .setMessage("Une vértices 3D próximos ao plano central X. As coordenadas UV continuam separadas para preservar costuras de textura. Triângulos que ficarem degenerados serão descartados. A operação altera a malha atual; exporte uma cópia antes se quiser preservar o estado anterior.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Soldar") { _, _ ->
                try {
                    val welded = doc.withWeldedCenterSeamX()
                    selectedObj = welded
                    renderer.setMesh(ObjMesh.parse(buildObjText(welded)))
                    status.text = "$selectedObjName • emenda central soldada • ${welded.vertices.size} vértices • ${welded.triangles.size} triângulos\n$selectedTextureName\n$selectedBinName"
                    Toast.makeText(this, "Emenda central processada. Exporte o OBJ para salvar.", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Falha ao soldar: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun showUvEditor() {
        val doc = selectedObj
        val texture = renderer.exportTexture()
        if (doc == null || doc.uvs.isEmpty() || texture == null) {
            Toast.makeText(this, "Abra um OBJ com UVs e carregue uma textura PNG primeiro.", Toast.LENGTH_LONG).show()
            texture?.recycle()
            return
        }
        val editor = UvEditorView(this, texture, doc.uvs, doc.uvTriangles, brushColor, brushSize, brushOpacity) { u, v ->
            renderer.paintUvAt(u, v, brushSize)
        }
        val editorPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val editorTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        editorTools.addView(button("Malha UV") { editor.toggleWireframe() })
        lateinit var symmetryPaintButton: Button
        symmetryPaintButton = button("Simetria: desligada") {
            val enabled = !editor.isSymmetricPaintEnabled()
            editor.setSymmetricPaint(enabled)
            symmetryPaintButton.text = if (enabled) "Simetria: ligada" else "Simetria: desligada"
            Toast.makeText(this, if (enabled) "Pintura espelhada em U=0,5 ativada." else "Pintura simétrica desativada.", Toast.LENGTH_SHORT).show()
        }
        editorTools.addView(symmetryPaintButton)
        var moveMode = false
        lateinit var moveButton: Button
        moveButton = button("Mover UV") {
            moveMode = !moveMode
            editor.setMoveUvMode(moveMode)
            moveButton.text = if (moveMode) "Pintar 2D" else "Mover UV"
        }
        editorTools.addView(moveButton)
        var regionMode = false
        lateinit var regionButton: Button
        regionButton = button("Selecionar região") {
            regionMode = !regionMode
            editor.setRegionSelectMode(regionMode)
            if (regionMode) { moveMode = false; moveButton.text = "Mover UV" }
            regionButton.text = if (regionMode) "Concluir seleção" else "Selecionar região"
        }
        editorTools.addView(regionButton)
        var lassoMode = false
        lateinit var lassoButton: Button
        lassoButton = button("Laço livre") {
            lassoMode = !lassoMode; editor.setLassoMode(lassoMode)
            if (lassoMode) { regionMode = false; regionButton.text = "Selecionar região"; moveMode = false; moveButton.text = "Mover UV" }
            lassoButton.text = if (lassoMode) "Concluir laço" else "Laço livre"
        }
        editorTools.addView(lassoButton)
        editorTools.addView(button("Centralizar") { editor.resetView() })
        editorPanel.addView(editorTools)
        editorPanel.addView(editor, LinearLayout.LayoutParams(-1, 560))
        val regionTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        regionTools.addView(button("Girar −5°") { editor.transformSelected(rotationDegrees = -5f) })
        regionTools.addView(button("Girar +5°") { editor.transformSelected(rotationDegrees = 5f) })
        regionTools.addView(button("Reduzir") { editor.transformSelected(scale = 0.95f) })
        regionTools.addView(button("Ampliar") { editor.transformSelected(scale = 1.05f) })
        regionTools.addView(button("↔ Simetria U 0,5") { editor.mirrorSelectedAbout(true, 0.5f) })
        regionTools.addView(button("↕ Simetria V 0,5") { editor.mirrorSelectedAbout(false, 0.5f) })
        regionTools.addView(button("←") { editor.nudgeSelected(-0.001f, 0f) })
        regionTools.addView(button("→") { editor.nudgeSelected(0.001f, 0f) })
        regionTools.addView(button("↑") { editor.nudgeSelected(0f, 0.001f) })
        regionTools.addView(button("↓") { editor.nudgeSelected(0f, -0.001f) })
        regionTools.addView(button("Limpar seleção") { editor.clearRegionSelection() })
        editorPanel.addView(regionTools)
        editorPanel.addView(TextView(this).apply {
            text = "Selecione por retângulo ou Laço livre. As linhas amarelas indicam U=0,5 e V=0,5. Simetria U espelha esquerda/direita em torno do centro da textura; Simetria V espelha cima/baixo. A seleção UV é transformada no OBJ; isso não cria automaticamente uma cópia da geometria 3D."
            textSize = 11f; setTextColor(0xFFE6EDF3.toInt()); setPadding(8, 5, 8, 5)
        })
        editorPanel.addView(fullButton("Exportar OBJ com UVs ajustadas") { saveObjPicker.launch("face_uv_editada.obj") })
        val dialog = AlertDialog.Builder(this)
            .setTitle("Editor UV 2D • ${texture.width} × ${texture.height}")
            .setView(editorPanel)
            .setPositiveButton("Concluir", null)
            .setNeutralButton("Salvar PNG") { _, _ -> saveTexturePicker.launch("face_uv_editada.png") }
            .create()
        dialog.setOnDismissListener {
            selectedObj?.let { doc ->
                try { renderer.setMesh(ObjMesh.parse(buildObjText(doc))) }
                catch (_: Exception) { /* mantém o último modelo válido se houver dados OBJ inconsistentes */ }
            }
            editor.release()
        }
        dialog.show()
    }

    private fun buildObjText(doc: ObjDocument): String {
        val out = StringBuilder()
        doc.vertices.forEach { v -> out.append("v ${v[0]} ${v[1]} ${v[2]}\n") }
        doc.uvs.forEach { uv -> out.append("vt ${uv[0]} ${uv[1]}\n") }
        // Smooth per-vertex normals are generated from the current triangle topology.
        val normals = Array(doc.vertices.size) { FloatArray(3) }
        doc.triangles.forEach { tri ->
            if (tri.size < 3 || tri.any { it !in doc.vertices.indices }) return@forEach
            val a = doc.vertices[tri[0]]; val b = doc.vertices[tri[1]]; val c = doc.vertices[tri[2]]
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            tri.forEach { idx -> normals[idx][0] += nx; normals[idx][1] += ny; normals[idx][2] += nz }
        }
        normals.forEach { n ->
            val length = kotlin.math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (length > 1e-12f) { n[0] /= length; n[1] /= length; n[2] /= length }
            out.append("vn ${n[0]} ${n[1]} ${n[2]}\n")
        }
        for (i in doc.triangles.indices) {
            val v = doc.triangles[i]; val uv = doc.uvTriangles.getOrNull(i)
            if (v.size < 3 || v.any { it !in doc.vertices.indices } || uv == null || uv.size < 3 || uv.any { it !in doc.uvs.indices }) continue
            out.append("f ${v[0] + 1}/${uv[0] + 1}/${v[0] + 1} ${v[1] + 1}/${uv[1] + 1}/${v[1] + 1} ${v[2] + 1}/${uv[2] + 1}/${v[2] + 1}\n")
        }
        return out.toString()
    }

    private fun saveEditedObj(uri: Uri) {
        try {
            val doc = selectedObj ?: throw IllegalStateException("Nenhum OBJ carregado.")
            val out = StringBuilder("# PES Face Studio 3D - OBJ com UVs ajustadas\n").append(buildObjText(doc))
            contentResolver.openOutputStream(uri)?.use { it.write(out.toString().toByteArray(Charsets.UTF_8)) }
                ?: throw IllegalStateException("Não foi possível criar o arquivo OBJ.")
            Toast.makeText(this, "OBJ exportado com UVs ajustadas.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Erro ao exportar OBJ: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun savePaintedTexture(uri: Uri) {
        try {
            val bitmap = renderer.exportTexture() ?: throw IllegalStateException("Carregue uma textura PNG antes de salvar.")
            contentResolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)) throw IllegalStateException("Falha ao gravar PNG.")
            } ?: throw IllegalStateException("Não foi possível criar o arquivo.")
            bitmap.recycle()
            Toast.makeText(this, "Textura pintada salva em PNG.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Erro ao salvar: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun chooseBrushColor() {
        val names = arrayOf("Vermelho", "Preto", "Branco", "Amarelo", "Azul", "Verde", "Tom de pele")
        val colors = intArrayOf(Color.RED, Color.BLACK, Color.WHITE, Color.YELLOW, Color.BLUE, Color.GREEN, Color.rgb(205, 155, 125))
        AlertDialog.Builder(this).setTitle("Cor do pincel").setItems(names) { _, which ->
            brushColor = colors[which]
            renderer.setBrush(brushColor, brushSize, brushOpacity, false)
            Toast.makeText(this, "Cor selecionada: ${names[which]}", Toast.LENGTH_SHORT).show()
        }.show()
    }

    private fun addTextureSlider(parent: LinearLayout, title: String, max: Int, initial: Int, onValue: (Int) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = TextView(this).apply {
            text = "$title: ${sliderDescription(title, initial)}"
            textSize = 10f; setTextColor(0xFFE6EDF3.toInt())
            layoutParams = LinearLayout.LayoutParams(112, -2)
        }
        val seek = SeekBar(this).apply {
            this.max = max
            progress = initial
            layoutParams = LinearLayout.LayoutParams(0, 32, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    label.text = "$title: ${sliderDescription(title, progress)}"
                    onValue(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        textureSeekBars[title] = seek
        row.addView(label); row.addView(seek)
        parent.addView(row, LinearLayout.LayoutParams(-1, 34))
    }

    private fun sliderDescription(title: String, value: Int): String = when (title) {
        "Posição horizontal", "Posição vertical" -> String.format(java.util.Locale.US, "%.2f", (value - 100) / 100f)
        "Escala" -> String.format(java.util.Locale.US, "%.2fx", 0.25f + value / 200f * 2.75f)
        "Rotação" -> "${value - 180}°"
        "Tamanho do pincel" -> "${value + 2}px"
        "Opacidade do pincel" -> "$value%"
        else -> value.toString()
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 11f
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(0, 48, 1f).apply { setMargins(2, 3, 2, 3) }
    }

    private fun fullButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 11f
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, 44).apply { setMargins(2, 2, 2, 2) }
    }

    private fun displayName(uri: Uri): String = contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (c.moveToFirst() && i >= 0) c.getString(i) else "arquivo"
    } ?: "arquivo"

    private fun openBin(uri: Uri) {
        try {
            val name = displayName(uri)
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            selectedBin = BinContainer.parse(bytes)
            selectedBinName = name
            status.text = "$selectedBinName carregado • payload ${selectedBin!!.payload.size} bytes\n$selectedObjName"
        } catch (e: Exception) {
            selectedBin = null
            status.text = "Falha ao abrir BIN: ${e.message ?: "erro desconhecido"}"
        }
    }

    private fun openObj(uri: Uri) {
        try {
            val name = displayName(uri)
            val source = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val doc = ObjDocument.parse(source)
            selectedObj = doc
            selectedObjName = name
            // Keep the existing renderer path for immediate visual inspection.
            renderer.setMesh(ObjMesh.parse(source))
            status.text = "$selectedObjName carregado • ${doc.vertices.size} vértices • ${doc.uvs.size} UVs • ${doc.triangles.size} triângulos\n$selectedBinName"
        } catch (e: Exception) {
            selectedObj = null
            status.text = "Falha ao abrir OBJ: ${e.message ?: "erro desconhecido"}"
        }
    }


    private fun openTexture(uri: Uri) {
        try {
            val name = displayName(uri)
            val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: throw IllegalArgumentException("Não foi possível decodificar a imagem PNG.")
            require(bitmap.width > 0 && bitmap.height > 0) { "Imagem PNG inválida." }
            renderer.setTexture(bitmap)
            selectedTextureName = "$name • ${bitmap.width} × ${bitmap.height}"
            status.text = "$selectedObjName\nTextura aplicada: $selectedTextureName\n$selectedBinName"
            Toast.makeText(this, "Textura carregada. Aplique um OBJ com coordenadas UV para visualizar corretamente.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            status.text = "Falha ao abrir PNG: ${e.message ?: "erro desconhecido"}"
        }
    }

    private fun runAnalysis() {
        val bin = selectedBin
        val obj = selectedObj
        if (bin == null || obj == null) {
            Toast.makeText(this, "Selecione primeiro o BIN e o OBJ correspondente.", Toast.LENGTH_LONG).show()
            return
        }
        val report = try { BinMeshAnalyzer.analyze(bin.payload, obj) }
        catch (e: Exception) { "Erro na análise: ${e.message}" }
        showReport("Relatório: $selectedBinName + $selectedObjName", report)
    }

    private fun showReport(title: String, report: String) {
        val text = TextView(this).apply {
            this.text = report
            textSize = 12f
            setTextColor(0xFFE6EDF3.toInt())
            setPadding(18, 14, 18, 14)
        }
        val scroll = ScrollView(this).apply { addView(text) }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton("Fechar", null)
            .setNeutralButton("Copiar relatório") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("PES Face Studio 3D", report))
                Toast.makeText(this, "Relatório copiado.", Toast.LENGTH_SHORT).show()
            }
            .show()
    }
}
