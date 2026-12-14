package com.orinel.unicraft.client

/** Virtual machine integration (helper process). Filled in by the VM milestone. */
object Vms {
    fun input(panel: Panel, kind: Int, u: Double, v: Double, key: Int): Int = -1
    /** Maps helper windows to VM sources and hides them from the plain window list. */
    fun resolve(rows: List<Source>): List<Source> = rows
    fun tick() {}
    fun shutdown() {}
}
