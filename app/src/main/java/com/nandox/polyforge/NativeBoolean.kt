package com.nandox.polyforge

/**
 * Manifold3D-backed solid Boolean kernel.
 * Inputs must describe closed, consistently oriented triangle solids.
 */
object NativeBoolean {
    private var loaded = false
    private var loadError: String? = null

    @Synchronized private fun ensureLoaded(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("polyforge_native")
            loaded = true
            true
        } catch (t: Throwable) {
            loadError = t.message ?: t.javaClass.simpleName
            false
        }
    }

    fun error(): String? = loadError

    fun apply(a: Mesh, b: Mesh, operation: Int): Mesh? {
        if (!ensureLoaded()) return null
        val av = FloatArray(a.vertices.size * 3)
        a.vertices.forEachIndexed { i, p ->
            av[i * 3] = p.x; av[i * 3 + 1] = p.y; av[i * 3 + 2] = p.z
        }
        val bv = FloatArray(b.vertices.size * 3)
        b.vertices.forEachIndexed { i, p ->
            bv[i * 3] = p.x; bv[i * 3 + 1] = p.y; bv[i * 3 + 2] = p.z
        }
        val ai = IntArray(a.faces.size * 3)
        a.faces.forEachIndexed { i, f -> ai[i * 3] = f.a; ai[i * 3 + 1] = f.b; ai[i * 3 + 2] = f.c }
        val bi = IntArray(b.faces.size * 3)
        b.faces.forEachIndexed { i, f -> bi[i * 3] = f.a; bi[i * 3 + 1] = f.b; bi[i * 3 + 2] = f.c }
        val flat = try { booleanMesh(av, ai, bv, bi, operation) } catch (_: Throwable) { null } ?: return null
        if (flat.isEmpty()) return Mesh("Boolean Result", mutableListOf(), mutableListOf())
        if (flat.size < 9 || flat.size % 9 != 0) return null
        val verts = mutableListOf<V3>()
        val faces = mutableListOf<Face>()
        for (i in flat.indices step 3) verts.add(V3(flat[i], flat[i + 1], flat[i + 2]))
        for (i in verts.indices step 3) faces.add(Face(i, i + 1, i + 2))
        return Mesh("Boolean Result", verts, faces.map { intArrayOf(it.a, it.b, it.c) }.toMutableList())
    }

    private external fun booleanMesh(
        aVertices: FloatArray, aIndices: IntArray,
        bVertices: FloatArray, bIndices: IntArray,
        operation: Int
    ): FloatArray?
}
