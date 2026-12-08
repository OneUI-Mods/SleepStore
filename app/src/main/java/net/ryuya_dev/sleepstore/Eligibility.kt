package net.ryuya_dev.sleepstore

import kotlin.jvm.JvmStatic

/**
 * 対象アプリおよび OS 環境の適用可否を判定する純粋ロジック。
 * メーカー名への固定依存を排除し、SDK 条件と対象契約・自動無効化シグナルの一致で判断する。
 */
object Eligibility {
    /** Android 15 (SDK 35) 以降であれば対象とし、実契約の一致で適用可否を決定する。 */
    @JvmStatic
    fun isSdkSupported(sdkInt: Int): Boolean = sdkInt >= 35

    /** DISABLED_UNTIL_USED かつ自動無効化シグナルが真の場合のみディープスリープ中と判定する。 */
    @JvmStatic
    fun isDeepSleeping(state: Int, samsungAutoDisabled: Boolean): Boolean {
        return state == 4 && samsungAutoDisabled
    }
}
