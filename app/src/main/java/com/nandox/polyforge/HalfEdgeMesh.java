package com.nandox.polyforge;

import java.util.*;

/** Malha poligonal Half-Edge. A triangulação é só para render e não altera as faces. */
public final class HalfEdgeMesh {
    public static final int BOUNDARY = -1, NON_MANIFOLD = -2;
    public static final class Edge {
        public int origin, face, next, prev, twin = BOUNDARY;
    }
    public final List<float[]> vertices = new ArrayList<>(), normals = new ArrayList<>();
    public final List<int[]> faces = new ArrayList<>();
    public final List<Edge> edges = new ArrayList<>();
    private final List<List<Integer>> vertexFaces = new ArrayList<>();

    public HalfEdgeMesh(List<float[]> points, List<int[]> polygons) {
        for (float[] p : points) vertices.add(p.clone());
        for (int[] f : polygons) faces.add(f.clone());
        rebuild();
    }

    public void rebuild() {
        edges.clear(); normals.clear(); vertexFaces.clear();
        for (int i = 0; i < vertices.size(); i++) vertexFaces.add(new ArrayList<>());
        Map<Long, List<Integer>> shared = new HashMap<>();
        for (int f = 0; f < faces.size(); f++) {
            int[] loop = faces.get(f);
            int start = edges.size(), n = loop.length;
            for (int i = 0; i < n; i++) {
                Edge e = new Edge();
                e.origin = loop[i]; e.face = f;
                e.next = start + (i + 1) % n; e.prev = start + (i + n - 1) % n;
                edges.add(e);
                vertexFaces.get(loop[i]).add(f);
                int a = loop[i], b = loop[(i + 1) % n];
                long key = ((long) Math.min(a, b) << 32) | Math.max(a, b);
                shared.computeIfAbsent(key, k -> new ArrayList<>()).add(start + i);
            }
            normals.add(normal(loop));
        }
        for (List<Integer> l : shared.values()) {
            if (l.size() == 1) continue;
            // Duas faces só são vizinhas se percorrem a aresta em sentidos opostos.
            boolean pair = l.size() == 2 && edges.get(l.get(0)).origin != edges.get(l.get(1)).origin;
            for (int i = 0; i < l.size(); i++) edges.get(l.get(i)).twin = pair ? l.get(1 - i) : NON_MANIFOLD;
        }
    }

    public int count(int twinKind) {
        int c = 0;
        for (Edge e : edges) if (e.twin == twinKind) c++;
        return c;
    }

    /** Atualiza apenas as normais das faces que usam o vértice. */
    public void moveVertex(int v, float x, float y, float z) {
        vertices.set(v, new float[]{x, y, z});
        for (int f : vertexFaces.get(v)) normals.set(f, normal(faces.get(f)));
    }

    private float[] normal(int[] loop) {
        float[] n = new float[3];
        for (int i = 0; i < loop.length; i++) {
            float[] a = vertices.get(loop[i]), b = vertices.get(loop[(i + 1) % loop.length]);
            n[0] += (a[1] - b[1]) * (a[2] + b[2]);
            n[1] += (a[2] - b[2]) * (a[0] + b[0]);
            n[2] += (a[0] - b[0]) * (a[1] + b[1]);
        }
        float len = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        if (len > 0) for (int i = 0; i < 3; i++) n[i] /= len;
        return n;
    }

    /** Ear clipping: aceita faces côncavas. Retorna índices de vértices. */
    public int[] triangulate(int f) {
        float[] n = normals.get(f);
        int drop = 0;
        for (int i = 1; i < 3; i++) if (Math.abs(n[i]) > Math.abs(n[drop])) drop = i;
        int x = (drop + 1) % 3, y = (drop + 2) % 3;
        float sign = n[drop] < 0 ? -1 : 1;
        List<Integer> loop = new ArrayList<>();
        for (int v : faces.get(f)) loop.add(v);
        int[] out = new int[(loop.size() - 2) * 3];
        int o = 0;
        while (loop.size() > 3) {
            int size = loop.size(), ear = 0;
            for (int i = 0; i < size; i++) {
                int a = loop.get((i + size - 1) % size), b = loop.get(i), c = loop.get((i + 1) % size);
                if (side(a, b, c, x, y) * sign <= 0) continue;
                boolean empty = true;
                for (int p : loop)
                    if (p != a && p != b && p != c && side(a, b, p, x, y) * sign >= 0
                            && side(b, c, p, x, y) * sign >= 0 && side(c, a, p, x, y) * sign >= 0) empty = false;
                if (empty) { ear = i; break; }
            }
            out[o++] = loop.get((ear + size - 1) % size);
            out[o++] = loop.get(ear);
            out[o++] = loop.get((ear + 1) % size);
            loop.remove(ear);
        }
        for (int v : loop) out[o++] = v;
        return out;
    }

    private float side(int a, int b, int c, int x, int y) {
        float[] p = vertices.get(a), q = vertices.get(b), r = vertices.get(c);
        return (q[x] - p[x]) * (r[y] - p[y]) - (q[y] - p[y]) * (r[x] - p[x]);
    }

    /** Extruda uma região de faces como um bloco, sem paredes internas. */
    public void extrude(Set<Integer> selected, float distance) {
        if (selected.isEmpty()) return;
        float[] dir = new float[3];
        Set<Integer> used = new LinkedHashSet<>(), border = new LinkedHashSet<>();
        List<int[]> rim = new ArrayList<>();
        for (int f : selected) {
            for (int i = 0; i < 3; i++) dir[i] += normals.get(f)[i];
            for (int v : faces.get(f)) used.add(v);
        }
        for (Edge e : edges) {
            if (!selected.contains(e.face)) continue;
            if (e.twin >= 0 && selected.contains(edges.get(e.twin).face)) continue;
            int b = edges.get(e.next).origin;
            rim.add(new int[]{e.origin, b});
            border.add(e.origin); border.add(b);
        }
        float len = (float) Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
        if (len == 0) return;
        Map<Integer, Integer> moved = new HashMap<>();
        for (int v : used) {
            float[] p = vertices.get(v).clone();
            for (int i = 0; i < 3; i++) p[i] += dir[i] / len * distance;
            if (border.contains(v)) { moved.put(v, vertices.size()); vertices.add(p); }
            else vertices.set(v, p);
        }
        for (int f : selected) {
            int[] loop = faces.get(f);
            for (int i = 0; i < loop.length; i++) loop[i] = moved.getOrDefault(loop[i], loop[i]);
        }
        for (int[] e : rim) faces.add(new int[]{e[0], e[1], moved.get(e[1]), moved.get(e[0])});
        rebuild();
    }
}
