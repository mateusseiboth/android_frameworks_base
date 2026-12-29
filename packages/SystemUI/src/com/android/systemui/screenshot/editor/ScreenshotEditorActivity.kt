/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.screenshot.editor

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.res.R
import com.android.systemui.screenshot.ActionIntentCreator
import com.android.systemui.screenshot.scroll.CropView
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * Draws, highlights, adds text and crops a screenshot right after it is taken. Opened by the Edit
 * action of the screenshot preview when no other screenshot editor is set up.
 *
 * Save writes the edited picture over the screenshot's own MediaStore entry, so the gallery keeps
 * one file. Share saves the same way first and then shares that file.
 */
class ScreenshotEditorActivity
@Inject
constructor(
    private val actionIntentCreator: ActionIntentCreator,
    @Main private val mainExecutor: Executor,
    @Background private val bgExecutor: Executor,
) : Activity(), MarkupView.Listener {

    private lateinit var screenshotUri: Uri
    private lateinit var markup: MarkupView
    private lateinit var cropView: CropView
    private lateinit var save: View
    private lateinit var share: View
    private lateinit var undo: View
    private lateinit var redo: View
    private lateinit var styleControls: View
    private val swatches = LinkedHashMap<Int, View>()

    private val toolButtons: Map<MarkupTool, Int> =
        mapOf(
            MarkupTool.PEN to R.id.editor_tool_pen,
            MarkupTool.HIGHLIGHTER to R.id.editor_tool_highlighter,
            MarkupTool.TEXT to R.id.editor_tool_text,
            MarkupTool.CROP to R.id.editor_tool_crop,
        )

    /** Width buttons: false is thin, true is thick. */
    private val widthButtons: Map<Boolean, Int> =
        mapOf(false to R.id.editor_width_thin, true to R.id.editor_width_thick)

    /** Ctrl shortcuts. Ctrl+Shift+Z is read as Ctrl+Y. */
    private val shortcuts: Map<Int, () -> Unit> =
        mapOf(
            KeyEvent.KEYCODE_Z to { markup.undo() },
            KeyEvent.KEYCODE_Y to { markup.redo() },
            KeyEvent.KEYCODE_S to { onSave() },
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            Log.e(TAG, "No screenshot to edit")
            finish()
            return
        }
        screenshotUri = uri

        window.setDecorFitsSystemWindows(false)
        setContentView(R.layout.screenshot_editor)
        requireViewById<View>(R.id.editor_root).setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsets.CONSUMED
        }

        markup = requireViewById(R.id.editor_markup)
        cropView = requireViewById(R.id.editor_crop)
        save = requireViewById(R.id.editor_save)
        share = requireViewById(R.id.editor_share)
        undo = requireViewById(R.id.editor_undo)
        redo = requireViewById(R.id.editor_redo)
        styleControls = requireViewById(R.id.editor_style_controls)
        markup.listener = this

        save.setOnClickListener { onSave() }
        share.setOnClickListener { onShare() }
        undo.setOnClickListener { markup.undo() }
        redo.setOnClickListener { markup.redo() }
        requireViewById<View>(R.id.editor_cancel).setOnClickListener { finishAndRemoveTask() }
        toolButtons.forEach { (tool, id) ->
            requireViewById<View>(id).setOnClickListener { selectTool(tool) }
        }
        widthButtons.forEach { (thick, id) ->
            requireViewById<View>(id).setOnClickListener { selectWidth(thick) }
        }
        buildSwatches()

        onHistoryChanged(canUndo = false, canRedo = false)
        selectTool(MarkupTool.PEN)
        selectColor(MarkupView.DEFAULT_COLOR)
        selectWidth(false)
        setExportEnabled(false)
        loadScreenshot(uri)
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        val action =
            shortcuts[shortcutKey(keyCode, event)] ?: return super.onKeyShortcut(keyCode, event)
        action()
        return true
    }

    override fun onImageBoundsChanged(bounds: RectF) {
        cropView.setExtraPadding(bounds.top.toInt(), (markup.height - bounds.bottom).toInt())
        cropView.setImageWidth(bounds.width().toInt())
    }

    override fun onHistoryChanged(canUndo: Boolean, canRedo: Boolean) {
        setActionEnabled(undo, canUndo)
        setActionEnabled(redo, canRedo)
    }

    override fun onTextRequested(x: Float, y: Float) {
        showTextDialog("") { text -> markup.addText(x, y, text) }
    }

    override fun onTextEditRequested(mark: TextMark) {
        showTextDialog(mark.text) { text -> markup.updateText(mark, text) }
    }

    private fun loadScreenshot(uri: Uri) {
        bgExecutor.execute {
            val bitmap =
                runCatching { decode(uri) }
                    .onFailure { Log.e(TAG, "Failed to load $uri", it) }
                    .getOrNull()
            mainExecutor.execute { onScreenshotLoaded(bitmap) }
        }
    }

    /** A software bitmap, so it can be drawn into the saved picture; very large ones are halved. */
    private fun decode(uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) {
            decoder,
            info,
            _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sampleSizeFor(info.size.width, info.size.height))
        }

    private fun onScreenshotLoaded(bitmap: Bitmap?) {
        if (isDestroyed) return
        if (bitmap == null) {
            showError(R.string.screenshot_editor_load_failed)
            finishAndRemoveTask()
            return
        }
        markup.showScreenshot(bitmap)
        setExportEnabled(true)
    }

    private fun selectTool(tool: MarkupTool) {
        val cropping = tool == MarkupTool.CROP
        // The crop handles need the picture's place on screen.
        if (cropping && markup.imageSize() == null) return
        markup.tool = tool
        markup.crop = if (cropping) null else keptArea()
        cropView.visibility = if (cropping) View.VISIBLE else View.GONE
        styleControls.visibility = if (cropping) View.INVISIBLE else View.VISIBLE
        toolButtons.forEach { (each, id) -> requireViewById<View>(id).isSelected = each == tool }
    }

    private fun selectColor(color: Int) {
        markup.markColor = color
        swatches.forEach { (each, view) -> view.background = swatchDrawable(each, each == color) }
    }

    private fun selectWidth(thick: Boolean) {
        markup.thick = thick
        widthButtons.forEach { (each, id) -> requireViewById<View>(id).isSelected = each == thick }
    }

    private fun buildSwatches() {
        val container = requireViewById<LinearLayout>(R.id.editor_swatches)
        val size = resources.getDimensionPixelSize(R.dimen.screenshot_editor_swatch_size)
        val margin = resources.getDimensionPixelSize(R.dimen.screenshot_editor_swatch_margin)
        PALETTE.forEach { (color, name) ->
            val swatch = View(this)
            swatch.contentDescription = getString(name)
            swatch.isFocusable = true
            swatch.setOnClickListener { selectColor(color) }
            val params = LinearLayout.LayoutParams(size, size)
            params.marginStart = margin
            params.marginEnd = margin
            container.addView(swatch, params)
            swatches[color] = swatch
        }
    }

    private fun swatchDrawable(color: Int, selected: Boolean): GradientDrawable {
        val ring =
            resources.getDimensionPixelSize(
                if (selected) R.dimen.screenshot_editor_swatch_ring_selected
                else R.dimen.screenshot_editor_swatch_ring
            )
        val drawable = GradientDrawable()
        drawable.shape = GradientDrawable.OVAL
        drawable.setColor(color)
        drawable.setStroke(ring, getColor(com.android.internal.R.color.materialColorOnSurface))
        return drawable
    }

    private fun showTextDialog(initial: String, onDone: (String) -> Unit) {
        val input = EditText(this)
        input.setText(initial)
        input.setSelection(initial.length)
        input.hint = getString(R.string.screenshot_editor_text_hint)
        input.inputType =
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val padding = resources.getDimensionPixelSize(R.dimen.screenshot_editor_dialog_padding)
        val container = FrameLayout(this)
        container.setPadding(padding, 0, padding, 0)
        container.addView(input)
        val dialog =
            AlertDialog.Builder(this)
                .setTitle(R.string.screenshot_editor_text_title)
                .setView(container)
                .setPositiveButton(R.string.screenshot_editor_text_done) { _, _ ->
                    onDone(input.text.toString().trim())
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun onSave() {
        exportEdited { finishAndRemoveTask() }
    }

    private fun onShare() {
        exportEdited { uri ->
            startActivity(actionIntentCreator.createShare(uri))
            finishAndRemoveTask()
        }
    }

    /** Writes the edited picture over the screenshot, then runs [onSaved] on the main thread. */
    private fun exportEdited(onSaved: (Uri) -> Unit) {
        if (!save.isEnabled) return
        val edited = markup.render(keptArea() ?: return) ?: return
        val uri = screenshotUri
        setExportEnabled(false)
        bgExecutor.execute {
            val saved =
                runCatching { write(uri, edited) }
                    .onFailure { Log.e(TAG, "Failed to save $uri", it) }
                    .isSuccess
            mainExecutor.execute { onExported(saved, uri, onSaved) }
        }
    }

    private fun onExported(saved: Boolean, uri: Uri, onSaved: (Uri) -> Unit) {
        if (isDestroyed) return
        if (!saved) {
            showError(R.string.screenshot_editor_save_failed)
            setExportEnabled(true)
            return
        }
        onSaved(uri)
    }

    private fun write(uri: Uri, bitmap: Bitmap) {
        val format = contentResolver.getType(uri)?.let { FORMATS[it] } ?: Bitmap.CompressFormat.PNG
        val stream = checkNotNull(contentResolver.openOutputStream(uri, "wt")) { "No stream" }
        stream.use { check(bitmap.compress(format, QUALITY, it)) { "Compress failed" } }
    }

    /** The crop, in screenshot pixels. Null until the screenshot is loaded. */
    private fun keptArea(): Rect? {
        val size = markup.imageSize() ?: return null
        return cropView.getCropBoundaries(size.width(), size.height())
    }

    private fun setExportEnabled(enabled: Boolean) {
        setActionEnabled(save, enabled)
        setActionEnabled(share, enabled)
        markup.isEnabled = enabled
    }

    private fun setActionEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        view.alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    private fun showError(message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun shortcutKey(keyCode: Int, event: KeyEvent): Int =
        if (event.isShiftPressed && keyCode == KeyEvent.KEYCODE_Z) KeyEvent.KEYCODE_Y else keyCode

    private fun sampleSizeFor(width: Int, height: Int): Int {
        var sample = 1
        while (width.toLong() / sample * (height / sample) * BYTES_PER_PIXEL > MAX_BITMAP_BYTES) {
            sample *= 2
        }
        return sample
    }

    companion object {
        private const val TAG = "ScreenshotEditor"
        private const val QUALITY = 100
        private const val DISABLED_ALPHA = 0.38f
        private const val BYTES_PER_PIXEL = 4
        /** Below what a canvas can draw in one go. */
        private const val MAX_BITMAP_BYTES = 64L * 1024 * 1024

        private val FORMATS: Map<String, Bitmap.CompressFormat> =
            mapOf(
                "image/png" to Bitmap.CompressFormat.PNG,
                "image/jpeg" to Bitmap.CompressFormat.JPEG,
                "image/webp" to Bitmap.CompressFormat.WEBP_LOSSLESS,
            )

        /** The pen colours and their names for screen readers. */
        private val PALETTE: List<Pair<Int, Int>> =
            listOf(
                MarkupView.DEFAULT_COLOR to R.string.screenshot_editor_color_red,
                0xFFFDD835.toInt() to R.string.screenshot_editor_color_yellow,
                0xFF43A047.toInt() to R.string.screenshot_editor_color_green,
                0xFF1E88E5.toInt() to R.string.screenshot_editor_color_blue,
                0xFF212121.toInt() to R.string.screenshot_editor_color_black,
                0xFFFFFFFF.toInt() to R.string.screenshot_editor_color_white,
            )
    }
}
