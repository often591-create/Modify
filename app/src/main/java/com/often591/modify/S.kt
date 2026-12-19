package com.often591.modify

import android.content.Context
import android.content.res.Resources

internal object S {
    @Volatile private var strings: Resources? = null

    @JvmStatic fun init(context: Context) {
        strings = (context.applicationContext ?: context).resources
    }

    @JvmStatic fun get(id: Int, vararg args: Any?): String {
        val res = strings ?: return ""
        return if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
    }
}
