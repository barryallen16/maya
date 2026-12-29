package app.maya.probe

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView

/** Probe IME: records structural editor info only, and commits injected text on request. */
class ProbeImeService : InputMethodService() {

    companion object {
        @Volatile
        var instance: ProbeImeService? = null
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onStartInput(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInput(editorInfo, restarting)
        writeEditorInfo(editorInfo)
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        writeEditorInfo(editorInfo)
    }

    private fun writeEditorInfo(editorInfo: EditorInfo?) {
        val json = ProbeJson.obj(
            "packageName" to (editorInfo?.packageName ?: ""),
            "inputType" to (editorInfo?.inputType ?: 0),
            "imeOptions" to (editorInfo?.imeOptions ?: 0),
            "fieldId" to (editorInfo?.let { Integer.toHexString(it.fieldId or 0) } ?: ""),
            "sdkInt" to Build.VERSION.SDK_INT,
        )
        try {
            ProbeFiles.writeResult(this, "ime_editor", json)
        } catch (_: Throwable) {
        }
    }

    override fun onCreateInputView(): View {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(TextView(this).apply { text = "Probe IME" })
        return layout
    }

    fun commitText(text: String): Boolean {
        val connection = currentInputConnection ?: return false
        return try {
            connection.commitText(text, 1)
        } catch (_: Throwable) {
            false
        }
    }
}
