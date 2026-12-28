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
import androidx.appcompat.app.AlertDialog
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

class MainActivity : AppCompatActivity() {
    private var content: LinearLayout? = null
    private var repairDialog: AlertDialog? = null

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
                insets
            },
        )
        // フレームワークの接続状態を先頭に表示する。
        statusStrip(
            getString(
                if (frameworkInjected) R.string.framework_active
                else R.string.framework_inactive,
            ),
            getString(R.string.framework_hint),
            frameworkInjected,
        )
        // ディープスリープ中のアプリの扱いを説明する。
        section(getString(R.string.protection_title))
        val protection = card()
        text(protection, getString(R.string.protection_body), 16, false, 0)
        // ストアアプリ向けクラッシュ保護の手動リセット設定。
        section(getString(R.string.crash_guard_title))
        val crashGuardCard = card()
        text(crashGuardCard, getString(R.string.crash_guard_description), 14, false, 10)
        val guardLabel = addStatusText(crashGuardCard, "")
        val resetButton = button(
            crashGuardCard,
            getString(R.string.crash_guard_reset),
            Runnable { FrameworkServiceConnection.resetCrashGuard() },
            filled = true,
        )
        FrameworkServiceConnection.resetInProgress.observe(this) { resetButton.isEnabled = !it }
        FrameworkServiceConnection.resetStatus.observe(this) { result ->
            guardLabel.text = when (result.status) {
                StoreCrashGuard.ResetStatus.SYNCED -> getString(R.string.crash_guard_status, result.epoch)
                StoreCrashGuard.ResetStatus.LOCAL_ONLY -> getString(R.string.crash_guard_pending, result.epoch)
                StoreCrashGuard.ResetStatus.FAILED -> getString(R.string.crash_guard_failed)
            }
        }
        FrameworkServiceConnection.resetResponse.observe(this) { result ->
            if (result == null) return@observe
            FrameworkServiceConnection.consumeResetResponse()
            val latest = FrameworkServiceConnection.resetStatus.value
            if (result.status == StoreCrashGuard.ResetStatus.LOCAL_ONLY && latest != null && latest.epoch >= result.epoch) {
                showResetResult(latest)
            } else {
                showResetResult(result)
            }
        }
        // 対応端末にのみ修復ツールを表示する。
        if (DeepSleepRepair.supported) {
            section(getString(R.string.repair_title))
            val repair = card()
            text(repair, getString(R.string.repair_description), 14, false, 14)
            val scan = button(repair, getString(R.string.repair_scan), Runnable {
                RepairCoordinator.start(applicationContext)
            }, filled = true)
            RepairCoordinator.state.observe(this) { result ->
                scan.isEnabled = result == null
                repairDialog?.dismiss()
                repairDialog = null
                if (result != null && result !== RepairCoordinator.State.Running) showRepairResult(result)
            }
        }
        // 設定手順とストアへのショートカットを一覧表示する。
        section(getString(R.string.setup_title))
        val integration = card()
        text(integration, getString(R.string.setup_body), 16, false, 4)
        for (i in Targets.PACKAGES.indices) {
            val installed = Targets.installedPackage(this, i)
            if (installed != null) store(integration, installed, Targets.LABELS[i])
        }
        footnote(getString(R.string.scope_notice))
        // アプリ情報と設定項目をまとめる。
        section(getString(R.string.about_title))
        val about = card(rows = true)
        infoRow(about, getString(R.string.version, BuildConfig.VERSION_NAME))
        divider(about)
        button(about, getString(R.string.language), Runnable { this.language() })
        divider(about)
        button(about, getString(R.string.source_code), Runnable { openSourceCode() })
        divider(about)
        layoutInflater.inflate(R.layout.material_you, about, true)
        bindMaterialYou(about)
        divider(about)
        button(about, getString(R.string.licenses), Runnable { this.licenses() })
    }

    private fun openSourceCode() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.browser_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showResetResult(result: StoreCrashGuard.ResetResult) {
        val message = when (result.status) {
            StoreCrashGuard.ResetStatus.SYNCED -> getString(R.string.crash_guard_reset_done, result.epoch)
            StoreCrashGuard.ResetStatus.LOCAL_ONLY -> getString(R.string.crash_guard_pending, result.epoch)
            StoreCrashGuard.ResetStatus.FAILED -> getString(R.string.crash_guard_failed)
        }
        MaterialAlertDialogBuilder(this)
            .setMessage(message)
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

    private fun showRepairResult(result: RepairCoordinator.State) {
        val dialog = MaterialAlertDialogBuilder(this)
            .setOnCancelListener { RepairCoordinator.dismiss(result) }
            .setPositiveButton(R.string.close) { _, _ -> RepairCoordinator.dismiss(result) }
        when (result) {
            RepairCoordinator.State.Running -> return
            RepairCoordinator.State.Unavailable -> dialog.setMessage(R.string.repair_unavailable)
            is RepairCoordinator.State.Candidates -> {
                val packages = result.packages
                if (packages.isEmpty()) {
                    dialog.setMessage(R.string.repair_none)
                } else {
                    dialog.setTitle(getString(R.string.repair_found, packages.size))
                        .setItems(packages.map { packageLabel(it) }.toTypedArray(), null)
                        .setNegativeButton(android.R.string.cancel) { _, _ -> RepairCoordinator.dismiss(result) }
                        .setPositiveButton(R.string.repair_apply) { _, _ ->
                            RepairCoordinator.start(applicationContext, result)
                        }
                }
            }
            is RepairCoordinator.State.Completed -> dialog.setMessage(
                getString(R.string.repair_result, result.repaired, result.skipped, result.failed),
            )
        }
        repairDialog = dialog.show()
    }

    override fun onDestroy() {
        repairDialog?.dismiss()
        repairDialog = null
        super.onDestroy()
    }

    private fun packageLabel(name: String): String =
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            name
        }

    private fun color(attr: Int): Int = MaterialColors.getColor(this, attr, javaClass.getName())

    /** 状態を色付きの点と太字で示し、その下に説明を添える。 */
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

    /** 各グループの見出しをテーマの基本色で表示する。 */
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

    private fun button(parent: LinearLayout, label: String?, action: Runnable, filled: Boolean = false): MaterialButton {
        if (filled) {
            // 主な操作にはテーマ色で塗りつぶしたボタンを使う。
            val primary = MaterialButton(this)
            primary.setText(label)
            primary.setMinHeight(dp(52))
            primary.setOnClickListener { action.run() }
            parent.addView(primary, LayoutParams(-1, -2))
            return primary
        }
        // その他の操作はカードの横幅いっぱいに並べる。
        val secondary =
            MaterialButton(
                this,
                null,
                androidx.appcompat.R.attr.borderlessButtonStyle,
            )
        secondary.setText(label)
        secondary.setMinHeight(dp(56))
        secondary.setMinimumHeight(dp(56))
        secondary.insetTop = 0
        secondary.insetBottom = 0
        secondary.cornerRadius = 0
        secondary.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        secondary.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        secondary.setPadding(dp(20), dp(8), dp(20), dp(8))
        TextViewCompat.setTextAppearance(
            secondary,
            com.google.android.material.R.style.TextAppearance_Material3_BodyLarge,
        )
        secondary.setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
        secondary.setOnClickListener { action.run() }
        parent.addView(secondary, LayoutParams(-1, -2))
        return secondary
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
        // 左にストア名、右にバージョンを表示する。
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
        // 修復ボタンと区別できるよう、ストアを開くボタンには淡い色を使う。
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
        val tags = LANGUAGE_TAGS
        val localeManager = getSystemService(LocaleManager::class.java)
        // 先頭ロケールの言語・文字体系・地域から選択中タグを判定する（id / in 両対応）。
        val currentTag = resolveLanguageTag(localeManager?.applicationLocales?.get(0))
        val selected = tags.indexOf(currentTag).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.language)
            .setSingleChoiceItems(
                arrayOf(
                    getString(R.string.system_language),
                    "日本語",
                    "English",
                    "简体中文",
                    "繁體中文",
                    "한국어",
                    "Русский",
                    "Português (Brasil)",
                    "Bahasa Indonesia",
                    "Türkçe",
                    "Español",
                ),
                selected,
                android.content.DialogInterface.OnClickListener {
                    dialog: DialogInterface?,
                    index: Int ->
                    localeManager?.applicationLocales = LocaleList.forLanguageTags(tags[index])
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

        internal val LANGUAGE_TAGS: Array<String> =
            arrayOf("", "ja", "en", "zh-CN", "zh-TW", "ko", "ru", "pt-BR", "id", "tr", "es")

        /** ロケールからアプリ内言語ピッカーに対応する BCP 47 タグを返す。 */
        internal fun resolveLanguageTag(locale: java.util.Locale?): String {
            if (locale == null) return ""
            return when (locale.language.lowercase(java.util.Locale.ROOT)) {
                "zh" -> {
                    val isTraditional =
                        locale.script.equals("Hant", ignoreCase = true) ||
                            locale.country.uppercase(java.util.Locale.ROOT) in setOf("TW", "HK", "MO")
                    if (isTraditional) "zh-TW" else "zh-CN"
                }
                // Java/Android の旧インドネシア語コード "in" と BCP 47 の "id" の両方に対応する。
                "id", "in" -> "id"
                "pt" -> "pt-BR"
                else -> locale.language.lowercase(java.util.Locale.ROOT)
            }
        }

        @JvmField @Volatile
        var frameworkInjected: Boolean = false
    }
}
