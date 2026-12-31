package com.nena.readaloud

import android.content.Context

/** 朗读设置对所有书统一生效。保留这些入口只为兼容阅读页里的调用,不再按书保存或恢复。 */
object SpeakCfg {
    fun enter(ctx: Context, id: String) {
        Voices.appCtx = ctx.applicationContext
    }

    fun commit(ctx: Context) {}

    fun leave(ctx: Context, id: String) {}
}
