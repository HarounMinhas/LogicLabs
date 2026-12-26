package com.logiclabs.core.circuit

/** Wire continuity only. Components never implicitly short pins or select a ground. */
data class CircuitTopology(
    val nodes: List<ElectricalNode>,
    val connections: List<CircuitConnection>,
    val ground: String?
) {
    /** Canonical net IDs include isolated nodes. No dependence on board geometry or insertion order. */
    fun resolveNets(): Map<String, String> {
        require(nodes.size <= 8192 && connections.size <= 16384) { "Topology limit" }
        val parent = nodes.associate { it.id to it.id }.toMutableMap()
        require(parent.size == nodes.size && parent.keys.all { it.length in 1..128 && it.isNotBlank() }) {
            "Invalid or duplicate node ID"
        }
        require(ground == null || ground in parent) { "Unknown ground node" }
        fun root(id: String): String {
            require(id in parent) { "Connection points to unknown node" }
            var n = id
            while (parent.getValue(n) != n) {
                parent[n] = parent.getValue(parent.getValue(n))
                n = parent.getValue(n)
            }
            return n
        }
        for (wire in connections) {
            val a = root(wire.first)
            val b = root(wire.second)
            if (a != b) parent[maxOf(a, b)] = minOf(a, b)
        }
        return parent.keys.associateWith(::root)
    }
}

fun CircuitModel.topology() = CircuitTopology(nodes, connections, ground)
