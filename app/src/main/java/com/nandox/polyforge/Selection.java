package com.nandox.polyforge;

import java.util.*;

public final class Selection {
    public static long key(int a, int b) { return ((long) Math.min(a, b) << 32) | Math.max(a, b); }

    private static Map<Long, List<Integer>> edgeFaces(List<int[]> polys) {
        Map<Long, List<Integer>> m = new HashMap<>();
        for (int f = 0; f < polys.size(); f++) {
            int[] p = polys.get(f);
            for (int i = 0; i < p.length; i++)
                m.computeIfAbsent(key(p[i], p[(i + 1) % p.length]), k -> new ArrayList<>()).add(f);
        }
        return m;
    }

    /** Anel: segue as arestas opostas dos quads. */
    public static Set<Long> ring(List<int[]> polys, long seed) {
        Map<Long, List<Integer>> m = edgeFaces(polys);
        Set<Long> out = new LinkedHashSet<>();
        Deque<Long> todo = new ArrayDeque<>(List.of(seed));
        while (!todo.isEmpty()) {
            long e = todo.pop();
            if (!m.containsKey(e) || !out.add(e)) continue;
            for (int f : m.get(e)) {
                int[] p = polys.get(f);
                for (int i = 0; p.length == 4 && i < 4; i++)
                    if (key(p[i], p[(i + 1) % 4]) == e) todo.push(key(p[(i + 2) % 4], p[(i + 3) % 4]));
            }
        }
        return out;
    }

    /** Loop: atravessa vértices de valência 4 pela aresta sem face em comum. */
    public static Set<Long> loop(List<int[]> polys, long seed) {
        Map<Long, List<Integer>> m = edgeFaces(polys);
        Map<Integer, List<Long>> around = new HashMap<>();
        for (long e : m.keySet())
            for (int v : new int[]{(int) (e >> 32), (int) e})
                around.computeIfAbsent(v, k -> new ArrayList<>()).add(e);
        Set<Long> out = new LinkedHashSet<>();
        if (!m.containsKey(seed)) return out;
        out.add(seed);
        for (int v : new int[]{(int) (seed >> 32), (int) seed}) {
            long e = seed;
            while (around.get(v).size() == 4) {
                long next = -1;
                for (long c : around.get(v))
                    if (c != e && Collections.disjoint(m.get(c), m.get(e))) next = c;
                if (next < 0 || !out.add(next)) break;
                e = next;
                v = (int) (e >> 32) == v ? (int) e : (int) (e >> 32);
            }
        }
        return out;
    }

    public static Set<Integer> linked(List<int[]> polys, Set<Integer> seedVertices) {
        Set<Integer> verts = new HashSet<>(seedVertices), out = new LinkedHashSet<>();
        for (boolean grew = true; grew; ) {
            grew = false;
            for (int f = 0; f < polys.size(); f++) {
                if (out.contains(f)) continue;
                boolean touch = false;
                for (int v : polys.get(f)) touch |= verts.contains(v);
                if (!touch) continue;
                for (int v : polys.get(f)) verts.add(v);
                out.add(f);
                grew = true;
            }
        }
        return out;
    }

    /** Expande enquanto o ângulo entre faces vizinhas não passa do limite. */
    public static Set<Integer> byAngle(HalfEdgeMesh mesh, Set<Integer> seeds, float degrees) {
        double min = Math.cos(Math.toRadians(degrees)) - 1e-5;
        Set<Integer> out = new LinkedHashSet<>(seeds);
        Deque<Integer> todo = new ArrayDeque<>(seeds);
        while (!todo.isEmpty()) {
            int f = todo.pop();
            for (HalfEdgeMesh.Edge e : mesh.edges) {
                if (e.face != f || e.twin < 0) continue;
                int g = mesh.edges.get(e.twin).face;
                float[] a = mesh.normals.get(f), b = mesh.normals.get(g);
                if (a[0] * b[0] + a[1] * b[1] + a[2] * b[2] >= min && out.add(g)) todo.push(g);
            }
        }
        return out;
    }
}
