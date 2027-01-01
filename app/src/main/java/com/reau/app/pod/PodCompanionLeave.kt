package com.reau.app.pod

import android.content.Context
import android.os.Build

/** Lets go of REau's association with the Pod at [address], if there is one; with [all], of every one that it has, since each is a Pod's. The address is only compared: it is not kept, nor said to any log. */
internal fun leavePodCompanion(context: Context, address: String, all: Boolean) {
    val manager = PodCompanionCheck.manager(context) ?: return
    fun its(other: String?) = all || address.isNotEmpty() && address.equals(other, ignoreCase = true)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        manager.myAssociations.filter { its(it.deviceMacAddress?.toString()) }.forEach { manager.disassociate(it.id) }
    } else {
        @Suppress("DEPRECATION")
        manager.associations.filter(::its).forEach(manager::disassociate)
    }
}
