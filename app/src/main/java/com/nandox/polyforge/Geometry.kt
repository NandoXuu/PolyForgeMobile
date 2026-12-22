package com.nandox.polyforge

import kotlin.math.*

data class V3(var x:Float,var y:Float,var z:Float) {
    operator fun plus(b:V3)=V3(x+b.x,y+b.y,z+b.z)
    operator fun minus(b:V3)=V3(x-b.x,y-b.y,z-b.z)
    operator fun times(s:Float)=V3(x*s,y*s,z*s)
    fun copyV()=V3(x,y,z)
}
data class Face(val a:Int,val b:Int,val c:Int)
data class Mesh(val name:String, val vertices:MutableList<V3>, val polys:MutableList<IntArray>, var pivot:V3=V3(0f,0f,0f)) {
    private var cache:List<Face>?=null
    var owner=IntArray(0); private set
    fun core()=HalfEdgeMesh(vertices.map{floatArrayOf(it.x,it.y,it.z)},polys)
    /** Triângulos derivados das faces; chame changed() após editar. */
    val faces:List<Face> get()=cache?:run {
        val h=core(); val out=ArrayList<Face>(); val own=ArrayList<Int>()
        for(f in polys.indices) { val t=h.triangulate(f)
            for(i in t.indices step 3){out.add(Face(t[i],t[i+1],t[i+2]));own.add(f)} }
        owner=own.toIntArray(); cache=out; out
    }
    val hidden=mutableSetOf<IntArray>()
    fun changed(){cache=null}
    fun shown(triangle:Int):Boolean { faces; return polys[owner[triangle]] !in hidden }
    fun edgeKeys():Set<Long> = polys.filter{it !in hidden}.flatMap{p->p.indices.map{Selection.key(p[it],p[(it+1)%p.size])}}.toSet()
    fun duplicate(newName:String)=Mesh(newName,vertices.map{it.copyV()}.toMutableList(),polys.map{it.copyOf()}.toMutableList(),pivot.copyV()).also{c->
        polys.forEachIndexed{i,p->if(p in hidden)c.hidden.add(c.polys[i])}}
}
data class Node(val name:String, val mesh:Mesh?, val parent:Int=-1, var position:V3=V3(0f,0f,0f), var rotation:V3=V3(0f,0f,0f), var scale:V3=V3(1f,1f,1f), val children:MutableList<Int> = mutableListOf())

object Primitives {
    fun cube(name:String="Cube"):Mesh {
        val v= mutableListOf(
            V3(-.5f,-.5f,-.5f),V3(.5f,-.5f,-.5f),V3(.5f,.5f,-.5f),V3(-.5f,.5f,-.5f),
            V3(-.5f,-.5f,.5f),V3(.5f,-.5f,.5f),V3(.5f,.5f,.5f),V3(-.5f,.5f,.5f))
                val quads=listOf(listOf(0,1,2,3),listOf(5,4,7,6),listOf(4,0,3,7),listOf(1,5,6,2),listOf(3,2,6,7),listOf(4,5,1,0))
        return Mesh(name,v,quads.map{intArrayOf(it[0],it[3],it[2],it[1])}.toMutableList())
    }
    fun plane(name:String="Plane"):Mesh {
        val v= mutableListOf(V3(-1f,0f,-1f),V3(1f,0f,-1f),V3(1f,0f,1f),V3(-1f,0f,1f))
        return Mesh(name,v, mutableListOf(intArrayOf(0,3,2,1)))
    }
    fun triangle(name:String="Triangle")=Mesh(name, mutableListOf(V3(0f,1f,0f),V3(-1f,-1f,0f),V3(1f,-1f,0f)), mutableListOf(intArrayOf(0,1,2)))
    fun uvSphere(name:String="Sphere", rings:Int=12, sectors:Int=18):Mesh {
        val v=mutableListOf<V3>(); val f=mutableListOf<IntArray>()
        for(r in 0..rings) { val phi=Math.PI*r/rings
            for(s in 0..sectors) { val theta=2*Math.PI*s/sectors
                v.add(V3((sin(phi)*cos(theta)).toFloat(),cos(phi).toFloat(),(sin(phi)*sin(theta)).toFloat()))
            }
        }
        for(r in 0 until rings) for(s in 0 until sectors) { val a=r*(sectors+1)+s;val b=a+sectors+1
            f.add(if(r==0)intArrayOf(a,b+1,b) else if(r==rings-1)intArrayOf(a,a+1,b) else intArrayOf(a,a+1,b+1,b))
        }
        return Mesh(name,v,f)
    }
}
