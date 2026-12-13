package dev.tapline

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val appName by lazy { getString(R.string.app_name) }
    private val palette by lazy { Palette(this) }
    private lateinit var choose: Button
    private lateinit var enable: Button
    private lateinit var title: TextView

    private fun text(label: String, size: Float, color: Int = palette.text, bold: Boolean = false) =
        TextView(this).apply {
            text = label
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
        }

    private fun button(label: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(if (primary) palette.onAccent else palette.accent)
        background = round(if (primary) palette.accent else palette.accentPanel, 24)
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { action() }
    }

    private fun LinearLayout.add(view: View, space: Int = 0, height: Int = WRAP_CONTENT) {
        addView(view, LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = dp(space) })
    }

    private fun LinearLayout.toggle(key: String, label: String, default: Boolean = true) {
        add(Switch(context).apply {
            text = label
            textSize = 16f
            setTextColor(palette.text)
            isChecked = settings.getBoolean(key, default)
            setOnCheckedChangeListener { _, on -> settings.edit().putBoolean(key, on).apply() }
        }, height = dp(50))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(palette.surface)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(21), dp(22), dp(21), dp(28))
        }
        scroll.addView(body)
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply { setImageResource(R.drawable.logo) }, dp(46), dp(46))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                add(text(appName, 31f, palette.text, true))
                add(text(getString(R.string.tagline), 15f, palette.accent))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = dp(12) })
        }
        body.add(header)
        title = text("", 15f, palette.secondary)
        body.add(title, 14)
        enable = button(getString(R.string.enable_keyboard, appName)) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        choose = button("Choose keyboard", true) { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        body.add(enable, 12, dp(46))
        body.add(choose, 9, dp(46))

        val practice = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            hint = "Try “teh” then space, or swipe “hello”"
            setHintTextColor(palette.secondary)
            setTextColor(palette.text)
            textSize = 18f
            gravity = Gravity.START or Gravity.TOP
            setPadding(dp(16), dp(15), dp(16), dp(12))
            background = round(palette.panel, 18)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            contentDescription = "Practice"
        }
        body.add(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text("Practice", 21f, palette.text, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(text("Swipe test", 15f, palette.accent, true).apply {
                setPadding(dp(12), dp(14), dp(12), dp(14))
                setOnClickListener { startActivity(Intent(this@MainActivity, CalibrationActivity::class.java)) }
            })
            addView(text("Clear", 15f, palette.accent).apply {
                setPadding(dp(15), dp(12), dp(6), dp(12))
                setOnClickListener { practice.text.clear() }
            })
        }, 14)
        body.add(practice, 3, dp(118))
        body.add(text("Type “can we meat at the park” and pause. Tap “meat → meet” to accept the change. Backspace undoes it.", 14f, palette.secondary), 10)
        body.add(text("OpenAI", 21f, palette.text, true), 20)
        body.add(text("After four swiped words and a pause, Thinkum can send up to 12 swipes’ candidate words and scores to OpenAI. These can reveal unsent drafts in any ordinary text field. API charges apply.", 14f, palette.secondary), 8)
        if (settings.contains(REVIEW_SECRET)) {
            body.toggle(REVIEW_ENABLED, "Review swipes with GPT", false)
            body.add(text("Tap a ✦ correction to accept it. Backspace undoes it. Typing continues offline when review is off or unavailable.", 14f, palette.secondary), 4)
            settings.getString(REVIEW_STATUS, null)?.let { body.add(text(it, 14f, palette.accent), 8) }
            body.add(button("Remove key from phone") {
                AlertDialog.Builder(this).setTitle("Remove the encrypted key?")
                    .setMessage("This turns off GPT review. You’ll need USB to set it up again.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ ->
                        removeReviewKey()
                        recreate()
                    }.show()
            }, 12, dp(46))
        } else {
            body.add(text("Offline only. Set up a personal key over USB to enable GPT review.", 14f, palette.accent, true), 8)
        }
        body.add(text("Typing", 21f, palette.text, true), 24)
        body.toggle(AUTO, "Correct typos on space")
        body.toggle(CONTEXT, "Use context for swipes")
        body.toggle(PHRASES, "Suggest phrases and edits")
        body.toggle(ROOMY, "Taller keys")
        body.toggle(CAPS, "Capitalize sentences", false)
        body.toggle(HAPTIC, "Key vibrations")
        body.toggle(LEARN, "Learn my style")
        body.add(text(getString(R.string.learning_description, appName), 14f, palette.secondary), 4)
        body.add(button("Forget learned words") {
            AlertDialog.Builder(this).setTitle("Forget learned words and phrases?")
                .setNegativeButton("Cancel", null).setPositiveButton("Forget") { _, _ ->
                    vocabulary.edit().clear().apply()
                    Toast.makeText(this, "Learned words and phrases cleared", Toast.LENGTH_SHORT).show()
                }.show()
        }, 15)
        body.add(text("English (US)    ·    $appName ${BuildConfig.VERSION_NAME}", 13f, palette.secondary), 22)
        setContentView(scroll)
        updateSetup()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateSetup()
    }

    private fun updateSetup() {
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true
        title.text = when {
            selected -> getString(R.string.keyboard_active, appName)
            enabled -> getString(R.string.choose_keyboard, appName)
            else -> getString(R.string.keyboard_setup, appName)
        }
        enable.visibility = if (enabled) View.GONE else View.VISIBLE
        choose.visibility = if (enabled && !selected) View.VISIBLE else View.GONE
    }

}
