package com.nandox.polyforge

import kotlin.math.*

/** Topology operations kept independent from Android UI. Faces are stored as triangles. */
object MeshOps {
    fun key(a:Int,b:Int)=(min(a,b).toLong() shl 32) or max(a,b).toLong()
    fun join(a:Mesh,b:Mesh,name:String=a.name):Mesh {
        val o=a.vertices.size
        return Mesh(name,(a.vertices+b.vertices).map{it.copyV()}.toMutableList(),
            (a.polys.map{it.copyOf()}+b.polys.map{p->IntArray(p.size){p[it]+o}}).toMutableList(),a.pivot.copyV())
    }
    fun mergeAtCenter(mesh:Mesh, indices:Set<Int>) {
        if(indices.isEmpty()) return
        val valid=indices.filter{it in mesh.vertices.indices}; if(valid.isEmpty())return
        val c=V3(valid.map{mesh.vertices[it].x}.average().toFloat(),valid.map{mesh.vertices[it].y}.average().toFloat(),valid.map{mesh.vertices[it].z}.average().toFloat())
        valid.forEach{mesh.vertices[it]=c.copyV()}
        mergeByDistance(mesh,0.00001f)
    }
    fun mergeByDistance(mesh:Mesh, threshold:Float=0.0001f) {
        val cellSize=threshold.coerceAtLeast(1e-8f)
        data class Cell(val x:Int,val y:Int,val z:Int)
        fun cell(p:V3)=Cell(floor(p.x/cellSize).toInt(),floor(p.y/cellSize).toInt(),floor(p.z/cellSize).toInt())
        val buckets=mutableMapOf<Cell,MutableList<Int>>()
        val remap=IntArray(mesh.vertices.size)
        val unique=mutableListOf<V3>()
        val limit=cellSize*cellSize
        mesh.vertices.forEachIndexed { i,p ->
            val c=cell(p);var found=-1
            loop@ for(dx in -1..1)for(dy in -1..1)for(dz in -1..1) {
                val candidates=buckets[Cell(c.x+dx,c.y+dy,c.z+dz)] ?: continue
                for(index in candidates) if(dist2(unique[index],p)<=limit) {found=index;break@loop}
            }
            if(found>=0)remap[i]=found else {
                val index=unique.size;remap[i]=index;unique.add(p.copyV())
                buckets.getOrPut(c){mutableListOf()}.add(index)
            }
        }
        val polys=mesh.polys.map{p->p.map{remap[it]}.distinct().toIntArray()}.filter{it.size>=3}
        mesh.vertices.clear();mesh.vertices.addAll(unique);mesh.polys.clear();mesh.polys.addAll(polys);mesh.changed()
    }
    private fun dist2(a:V3,b:V3)=((a.x-b.x).pow(2)+(a.y-b.y).pow(2)+(a.z-b.z).pow(2))
    fun inset(mesh:Mesh,amount:Float) {
        val t=amount.coerceIn(0f,.95f); val sides=mutableListOf<IntArray>()
        for(f in mesh.polys.indices) {
            val p=mesh.polys[f]; val c=center(mesh,p)
            val inner=IntArray(p.size){val v=mesh.vertices[p[it]];mesh.vertices.add(v+(c-v)*t);mesh.vertices.lastIndex}
            for(i in p.indices){val j=(i+1)%p.size;sides.add(intArrayOf(p[i],p[j],inner[j],inner[i]))}
            mesh.polys[f]=inner
        }
        mesh.polys.addAll(sides);mesh.changed()
    }
    private fun center(mesh:Mesh,p:IntArray)=p.fold(V3(0f,0f,0f)){s,i->s+mesh.vertices[i]}*(1f/p.size)

    fun bisectHalf(mesh:Mesh,axis:Int,epsilon:Float=1e-6f):Mesh {
        val out=Mesh(mesh.name,mutableListOf(),mutableListOf(),mesh.pivot.copyV())
        fun coord(p:V3)=when(axis){0->p.x;1->p.y;else->p.z}
        val map=mutableMapOf<V3,Int>()
        for(p in mesh.polys) {
            val clip=mutableListOf<V3>()
            for(i in p.indices) {
                val cur=mesh.vertices[p[i]];val prev=mesh.vertices[p[(i+p.size-1)%p.size]]
                val inside=coord(cur)>=-epsilon
                if(inside!=(coord(prev)>=-epsilon)) clip.add(prev+(cur-prev)*(-coord(prev)/(coord(cur)-coord(prev))))
                if(inside)clip.add(cur.copyV())
            }
            val ids=clip.map{v->map.getOrPut(v){out.vertices.add(v.copyV());out.vertices.lastIndex}}.distinct()
            if(ids.size>=3)out.polys.add(ids.toIntArray())
        }
        return out
    }

    fun subdivide(mesh:Mesh,cuts:Int=1,smooth:Float=0f) {
        repeat(cuts.coerceIn(1,4)) {
            val old=mesh.vertices.size; val mids=mutableMapOf<Long,Int>(); val near=Array(old){mutableSetOf<V3>()}
            fun mid(a:Int,b:Int)=mids.getOrPut(key(a,b)){
                near[a].add(mesh.vertices[b].copyV());near[b].add(mesh.vertices[a].copyV())
                mesh.vertices.add((mesh.vertices[a]+mesh.vertices[b])*.5f);mesh.vertices.lastIndex}
            val out=mutableListOf<IntArray>()
            for(p in mesh.polys) {
                mesh.vertices.add(center(mesh,p));val c=mesh.vertices.lastIndex;val n=p.size
                for(i in 0 until n)out.add(intArrayOf(p[i],mid(p[i],p[(i+1)%n]),c,mid(p[(i+n-1)%n],p[i])))
            }
            if(smooth>0f)for(i in 0 until old)if(near[i].isNotEmpty()){
                val avg=near[i].fold(V3(0f,0f,0f)){s,v->s+v}*(1f/near[i].size)
                mesh.vertices[i]=mesh.vertices[i]+(avg-mesh.vertices[i])*smooth}
            mesh.polys.clear();mesh.polys.addAll(out);mesh.changed()
        }
    }

    /** Percorre o anel de quads nos dois sentidos a partir da aresta. */
    fun loopCut(mesh:Mesh,seed:Long,cuts:Int=1):Boolean {
        val n=cuts.coerceIn(1,16)
        val quads=mutableMapOf<Int,Int>(); val queue=mutableListOf(seed); var head=0
        while(head<queue.size) {
            val e=queue[head++]
            mesh.polys.forEachIndexed { f,p->
                if(p.size==4&&f !in quads) (0..3).firstOrNull{key(p[it],p[(it+1)%4])==e}?.let{i->
                    quads[f]=i;queue.add(key(p[(i+2)%4],p[(i+3)%4]))}
            }
        }
        if(quads.isEmpty())return false
        val points=mutableMapOf<Long,List<Int>>()
        fun line(a:Int,b:Int):List<Int> {
            val inner=points.getOrPut(key(a,b)){
                val p=mesh.vertices[min(a,b)];val q=mesh.vertices[max(a,b)]
                (1..n).map{mesh.vertices.add(p+(q-p)*(it.toFloat()/(n+1)));mesh.vertices.lastIndex}}
            return listOf(a)+(if(a<b)inner else inner.reversed())+b
        }
        val added=mutableListOf<IntArray>()
        for((f,i) in quads) {
            val p=mesh.polys[f]
            val l=line(p[i],p[(i+1)%4]);val r=line(p[(i+3)%4],p[(i+2)%4])
            for(s in 0..n)added.add(intArrayOf(l[s],l[s+1],r[s+1],r[s]))
        }
        for(f in mesh.polys.indices) if(f !in quads) {
            val p=mesh.polys[f]
            mesh.polys[f]=p.indices.flatMap{val a=p[it];val b=p[(it+1)%p.size]
                if(key(a,b) in points)line(a,b).dropLast(1) else listOf(a)}.toIntArray()
        }
        val keep=mesh.polys.filterIndexed{f,_->f !in quads}+added
        mesh.polys.clear();mesh.polys.addAll(keep);mesh.changed()
        return true
    }

    fun bridgeBoundaryLoops(mesh:Mesh):Boolean {
        val h=mesh.core()
        val next=h.edges.filter{it.twin== -1}.associate{h.edges[it.next].origin to it.origin}.toMutableMap()
        val loops=mutableListOf<List<Int>>()
        while(next.isNotEmpty()) {
            val start=next.keys.first();val loop=mutableListOf<Int>();var v=start
            while(true){loop.add(v);v=next.remove(v)?:break}
            if(v==start||loop.size>=3)loops.add(loop)
        }
        if(loops.size!=2||loops[0].size!=loops[1].size)return false
        val a=loops[0];val b=loops[1];val n=a.size
        fun d(i:Int,j:Int):Float{val v=mesh.vertices[a[i]]-mesh.vertices[b[j]];return v.x*v.x+v.y*v.y+v.z*v.z}
        val o=(0 until n).minByOrNull{d(0,it)}!!
        for(i in 0 until n){val j=(i+1)%n;mesh.polys.add(intArrayOf(a[i],a[j],b[(o-j+n)%n],b[(o-i+n)%n]))}
        mesh.changed();return true
    }

    fun extrudeFace(mesh:Mesh,triangle:Int,distance:Float):Boolean {
        if(triangle !in mesh.faces.indices)return false
        val h=mesh.core();h.extrude(setOf(mesh.owner[triangle]),distance)
        mesh.vertices.clear();h.vertices.forEach{mesh.vertices.add(V3(it[0],it[1],it[2]))}
        mesh.polys.clear();mesh.polys.addAll(h.faces);mesh.changed();return true
    }
}
