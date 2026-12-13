package net.ryuya_dev.sleepstore

import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.DialogInterface
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.LocaleList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.widget.TextViewCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.divider.MaterialDivider
import java.io.IOException
import java.nio.charset.StandardCharsets
import org.json.JSONArray

class MainActivity : AppCompatActivity() {
    private var content: LinearLayout? = null
    private var crashGuardStatusView: TextView? = null
    private var repairBusy = false
    private val repairWorker by lazy { BackgroundExecutors.serial("SleepStore-repair", daemon = true) }

    public override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this)
        root.setOrientation(LinearLayout.VERTICAL)
        root.setBackgroundColor(color(com.google.android.material.R.attr.colorSurface))
        val toolbar = MaterialToolbar(this)
        toolbar.setTitle(R.string.app_name)
        toolbar.setTitleTextAppearance(
            this,
            com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall,
        )
        root.addView(toolbar, LayoutParams(-1, dp(64)))
        val scroll = ScrollView(this)
        scroll.setFillViewport(true)
        content = LinearLayout(this)
        content!!.setOrientation(LinearLayout.VERTICAL)
        val side = dp(maxOf(16, (resources.configuration.screenWidthDp - 640) / 2))
        content!!.setPadding(side, dp(8), side, dp(32))
        scroll.addView(content)
        root.addView(scroll, LayoutParams(-1, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(
            root,
            OnApplyWindowInsetsListener { view: View?, insets: WindowInsetsCompat? ->
                val bars = insets!!.getInsets(Type.systemBars() or Type.displayCutout())
                view!!.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets!!
            },
        )
        // 1. Status first: the one thing users need at a glance.
        statusStrip(
            getString(
                if (frameworkInjected) R.string.framework_active
                else R.string.framework_inactive,
            ),
            getString(R.string.framework_hint),
            frameworkInjected,
        )
        // 2. What it does.
        section(getString(R.string.protection_title))
        val protection = card()
        text(protection, getString(R.string.protection_body), 16, false, 0)
        // 2.5. ストアアプリ向けクラッシュ保護の手動リセット設定。
        section(getString(R.string.crash_guard_title))
        val crashGuardCard = card()
        text(crashGuardCard, getString(R.string.crash_guard_description), 14, false, 10)
        crashGuardStatusView = addStatusText(
            crashGuardCard,
            getString(R.string.crash_guard_status, StoreCrashGuard.readLocalResetEpoch(this)),
        )
        button(
            crashGuardCard,
            getString(R.string.crash_guard_reset),
            Runnable { resetCrashGuard() },
            filled = true,
        )
        // 3. Optional repair tool.
        if (DeepSleepRepair.supported) {
            section(getString(R.string.repair_title))
            val repair = card()
            text(repair, getString(R.string.repair_description), 14, false, 14)
            button(repair, getString(R.string.repair_scan), Runnable { checkDeepSleep() }, filled = true)
        }
        // 4. Setup + store shortcuts as a list.
        section(getString(R.string.setup_title))
        val integration = card()
        text(integration, getString(R.string.setup_body), 16, false, 4)
        for (i in Targets.PACKAGES!!.indices) {
            val installed = Targets.installedPackage(this, i)
            if (installed != null) store(integration, installed, Targets.LABELS[i])
        }
        footnote(getString(R.string.scope_notice))
        // 5. About as a settings-style list of rows.
        section(getString(R.string.about_title))
        val about = card(rows = true)
        infoRow(about, getString(R.string.version, BuildConfig.VERSION_NAME))
        divider(about)
        button(about, getString(R.string.language), Runnable { this.language() })
        divider(about)
        button(
            about,
            getString(R.string.source_code),
            Runnable { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.SOURCE))) },
        )
        divider(about)
        layoutInflater.inflate(R.layout.material_you, about, true)
        bindMaterialYou(about)
        divider(about)
        button(about, getString(R.string.licenses), Runnable { this.licenses() })
    }

    /** ストアアプリ向けクラッシュ保護のリセット世代番号を更新し、commit() で即時反映する。 */
    private fun resetCrashGuard() {
        val nextEpoch = FrameworkServiceConnection.resetCrashGuard(applicationContext)
        crashGuardStatusView?.text = getString(R.string.crash_guard_status, nextEpoch)
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.crash_guard_reset_done, nextEpoch))
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private fun addStatusText(parent: LinearLayout, value: String): TextView {
        val label = TextView(this)
        label.text = value
        TextViewCompat.setTextAppearance(
            label,
            com.google.android.material.R.style.TextAppearance_Material3_LabelLarge,
        )
        label.setTextColor(color(androidx.appcompat.R.attr.colorPrimary))
        parent.addView(label, LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        return label
    }

    private fun checkDeepSleep(packages: List<String>? = null) {
        if (repairBusy) return
        repairBusy = true
        repairWorker.execute {
            val result = runCatching { DeepSleepRepair.run(applicationContext, packages) }
            runOnUiThread {
                repairBusy = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                val response = result.getOrElse {
                    MaterialAlertDialogBuilder(this)
                        .setMessage(R.string.repair_unavailable)
                        .setPositiveButton(R.string.close, null)
                        .show()
                    return@runOnUiThread
                }
                if (packages == null) {
                    val candidates = response.getJSONArray("packages").strings()
                    if (candidates.isEmpty()) {
                        MaterialAlertDialogBuilder(this).setMessage(R.string.repair_none)
                            .setPositiveButton(R.string.close, null).show()
                    } else {
                        MaterialAlertDialogBuilder(this)
                            .setTitle(getString(R.string.repair_found, candidates.size))
                            .setItems(candidates.map { packageLabel(it) }.toTypedArray(), null)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.repair_apply) { _, _ -> checkDeepSleep(candidates) }
                            .show()
                    }
                } else {
                    val repaired = response.getJSONArray("repaired").length()
                    val skipped = response.getInt("skipped")
                    val failed = response.getJSONArray("failed").length()
                    MaterialAlertDialogBuilder(this)
                        .setMessage(getString(R.string.repair_result, repaired, skipped, failed))
                        .setPositiveButton(R.string.close, null)
                        .show()
                }
            }
        }
    }

    private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }

    private fun packageLabel(name: String): String =
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            name
        }

    private fun color(attr: Int): Int = MaterialColors.getColor(this, attr, javaClass.getName())

    /** Compact status strip: dot + bold state, quiet explanation underneath. */
    private fun statusStrip(state: String, hint: String, ok: Boolean) {
        val accent =
            color(
                if (ok) androidx.appcompat.R.attr.colorPrimary
                else com.google.android.material.R.attr.colorTertiary,
            )
        val card = MaterialCardView(this)
        card.setRadius(dp(18).toFloat())
        card.setCardElevation(0f)
        card.setStrokeWidth(dp(1))
        card.setStrokeColor(accent)
        card.setCardBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainerHigh))
        val row = LinearLayout(this)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setPadding(dp(18), dp(16), dp(18), dp(16))
        val dot = View(this)
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
        }
        dot.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.addView(dot, LayoutParams(dp(10), dp(10)).apply { topMargin = dp(6); marginEnd = dp(14) })
        val column = LinearLayout(this)
        column.setOrientation(LinearLayout.VERTICAL)
        text(column, state, 16, true, 4)
        text(column, hint, 13, false, 0)
        row.addView(column, LayoutParams(0, -2, 1f))
        card.addView(row)
        content!!.addView(card, LayoutParams(-1, -2).apply { topMargin = dp(4) })
    }

    /** Small primary-coloured label that introduces each group. */
    private fun section(title: String) {
        val label = TextView(this)
        label.setText(title)
        TextViewCompat.setTextAppearance(
            label,
            com.google.android.material.R.style.TextAppearance_Material3_LabelLarge,
        )
        label.setTextColor(color(androidx.appcompat.R.attr.colorPrimary))
        label.letterSpacing = 0.04f
        label.setPadding(dp(4), dp(28), dp(4), dp(10))
        ViewCompat.setAccessibilityHeading(label, true)
        content!!.addView(label, LayoutParams(-1, -2))
    }

    private fun footnote(value: String) {
        val text = TextView(this)
        text.setText(value)
        TextViewCompat.setTextAppearance(
            text,
            com.google.android.material.R.style.TextAppearance_Material3_BodySmall,
        )
        text.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant))
        text.setLineSpacing(dp(2).toFloat(), 1f)
        text.setPadding(dp(8), dp(10), dp(8), 0)
        content!!.addView(text, LayoutParams(-1, -2))
    }

    private fun card(rows: Boolean = false): LinearLayout {
        val card = MaterialCardView(this)
        card.setRadius(dp(22).toFloat())
        card.setStrokeWidth(0)
        card.setCardElevation(0f)
        card.setCardBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainerHigh))
        content!!.addView(card, LayoutParams(-1, -2))
        val inner = LinearLayout(this)
        inner.setOrientation(LinearLayout.VERTICAL)
        if (rows) inner.setPadding(0, dp(4), 0, dp(4))
        else inner.setPadding(dp(20), dp(18), dp(20), dp(18))
        card.addView(inner)
        return inner
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(
            MaterialDivider(this).apply {
                dividerInsetStart = dp(20)
                dividerInsetEnd = dp(20)
            },
            LayoutParams(-1, -2),
        )
    }

    private fun infoRow(parent: LinearLayout, value: String) {
        val text = TextView(this)
        text.setText(value)
        TextViewCompat.setTextAppearance(
            text,
            com.google.android.material.R.style.TextAppearance_Material3_BodyLarge,
        )
        text.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant))
        text.minHeight = dp(52)
        text.gravity = Gravity.CENTER_VERTICAL
        text.setPadding(dp(20), dp(8), dp(20), dp(8))
        parent.addView(text, LayoutParams(-1, -2))
    }

    private fun text(parent: LinearLayout, value: String?, size: Int, title: Boolean, bottom: Int) {
        val text = TextView(this)
        text.setText(value)
        TextViewCompat.setTextAppearance(
            text,
            if (title && size >= 20) com.google.android.material.R.style.TextAppearance_Material3_TitleLarge
            else if (title) com.google.android.material.R.style.TextAppearance_Material3_TitleMedium
            else if (size >= 16)
                com.google.android.material.R.style.TextAppearance_Material3_BodyLarge
            else if (size >= 14)
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium
            else com.google.android.material.R.style.TextAppearance_Material3_BodySmall,
        )
        text.setTextColor(
            color(
                if (!title && size < 16) com.google.android.material.R.attr.colorOnSurfaceVariant
                else com.google.android.material.R.attr.colorOnSurface,
            ),
        )
        if (!title) text.setLineSpacing(dp(2).toFloat(), 1f)
        val p = LayoutParams(-1, -2)
        p.bottomMargin = dp(bottom)
        parent.addView(text, p)
    }

    private fun button(parent: LinearLayout, label: String?, action: Runnable, filled: Boolean = false) {
        if (filled) {
            // Primary action: default filled Material 3 button, theme colors.
            val f = MaterialButton(this)
            f.setText(label)
            f.setMinHeight(dp(52))
            f.setOnClickListener(android.view.View.OnClickListener { v: View? -> action.run() })
            parent.addView(f, LayoutParams(-1, -2))
            return
        }
        // Secondary actions render as full-width list rows inside a grouped card.
        val b =
            MaterialButton(
                this,
                null,
                androidx.appcompat.R.attr.borderlessButtonStyle,
            )
        b.setText(label)
        b.setMinHeight(dp(56))
        b.setMinimumHeight(dp(56))
        b.insetTop = 0
        b.insetBottom = 0
        b.cornerRadius = 0
        b.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        b.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        b.setPadding(dp(20), dp(8), dp(20), dp(8))
        TextViewCompat.setTextAppearance(
            b,
            com.google.android.material.R.style.TextAppearance_Material3_BodyLarge,
        )
        b.setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
        b.setOnClickListener(android.view.View.OnClickListener { v: View? -> action.run() })
        parent.addView(b, LayoutParams(-1, -2))
    }

    private fun store(parent: LinearLayout, pkg: String?, name: Int) {
        var version: String?
        try {
            version = getPackageManager().getPackageInfo(pkg!!, 0).versionName
        } catch (e: Exception) {
            version = getString(R.string.not_installed)
        }
        parent.addView(
            MaterialDivider(this),
            LayoutParams(-1, -2).apply {
                topMargin = dp(14)
                bottomMargin = dp(14)
            },
        )
        // Name on the left, version as a small pill on the right.
        val header = LinearLayout(this)
        header.setOrientation(LinearLayout.HORIZONTAL)
        header.gravity = Gravity.CENTER_VERTICAL
        text(header, getString(name), 16, true, 0)
        (header.getChildAt(0).layoutParams as LayoutParams).apply {
            width = 0
            weight = 1f
        }
        val pill = TextView(this)
        pill.setText(
            if (version == getString(R.string.not_installed)) version
            else getString(R.string.version, version ?: "—")
        )
        TextViewCompat.setTextAppearance(
            pill,
            com.google.android.material.R.style.TextAppearance_Material3_LabelMedium,
        )
        pill.setTextColor(color(com.google.android.material.R.attr.colorOnSecondaryContainer))
        pill.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(color(com.google.android.material.R.attr.colorSecondaryContainer))
        }
        pill.setPadding(dp(10), dp(4), dp(10), dp(4))
        header.addView(pill, LayoutParams(-2, -2).apply { marginStart = dp(12) })
        parent.addView(header, LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        // Tonal action button: clear but not as loud as the primary repair action.
        val open = MaterialButton(this)
        open.setText(getString(R.string.open_store, getString(name)))
        open.setMinHeight(dp(48))
        open.backgroundTintList =
            ColorStateList.valueOf(color(com.google.android.material.R.attr.colorSecondaryContainer))
        open.setTextColor(color(com.google.android.material.R.attr.colorOnSecondaryContainer))
        open.setOnClickListener {
            val launch = getPackageManager().getLaunchIntentForPackage(pkg!!)
            if (launch == null) {
                Toast.makeText(this, R.string.store_unavailable, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                startActivity(launch)
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.store_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
        parent.addView(open, LayoutParams(-1, -2))
    }

    private fun language() {
        val tags = arrayOf<String?>("", "ja", "en")
        val current =
            getSystemService<LocaleManager?>(LocaleManager::class.java)
                ?.getApplicationLocales()
                ?.toLanguageTags()
                .orEmpty()
        var selected: Int = 0
        for (i in tags.indices) if (tags[i] == current) selected = i
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.language)
            .setSingleChoiceItems(
                arrayOf<String?>(getString(R.string.system_language), "日本語", "English"),
                selected,
                android.content.DialogInterface.OnClickListener {
                    dialog: DialogInterface?,
                    index: Int ->
                    getSystemService<LocaleManager?>(LocaleManager::class.java)
                        ?.setApplicationLocales(LocaleList.forLanguageTags(tags[index]))
                    dialog!!.dismiss()
                },
            )
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun licenses() = LicenseDocuments.show(this)

    private fun dp(n: Int): Int {
        return Math.round(n * getResources().getDisplayMetrics().density)
    }

    companion object {
        const val SOURCE: String = "https://github.com/ryuya0124/SleepStore"

        @JvmField @Volatile
        var frameworkInjected: Boolean = false
    }
}
