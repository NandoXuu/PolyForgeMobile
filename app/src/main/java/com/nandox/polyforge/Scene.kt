package com.nandox.polyforge

import kotlin.math.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import android.opengl.GLSurfaceView
import android.opengl.GLES20
import android.opengl.Matrix

class Scene {
    val nodes= mutableListOf<Node>()
    var selected=0
    var cameraYaw=35f; var cameraPitch=25f; var distance=5f
    var wireframe=false
    var editMode="OBJECT"
    val selectedVertices=mutableSetOf<Int>()
    val selectedEdges=mutableSetOf<Long>()
    val selectedFaces=mutableSetOf<Int>()
    var mirrorAxis=-1
    var mirrorMerge=true
    var mirrorThreshold=0.0001f
    private data class MirrorCacheEntry(val signature:Int,val axis:Int,val merge:Boolean,val threshold:Float,val mesh:Mesh)
    private val mirrorCaches=java.util.IdentityHashMap<Mesh,MirrorCacheEntry>()
    var booleanError:String?=null
    var multi=false; var box=false
    private data class State(val nodes:List<Node>,val selected:Int)
    private val undoStack=ArrayDeque<State>(); private val redoStack=ArrayDeque<State>()
    private fun state()=State(nodes.map{it.copy(mesh=it.mesh?.duplicate(it.mesh.name),position=it.position.copyV(),rotation=it.rotation.copyV(),scale=it.scale.copyV(),children=it.children.toMutableList())},selected)
    fun push(){undoStack.addLast(state());if(undoStack.size>30)undoStack.removeFirst();redoStack.clear()}
    fun undo(redo:Boolean=false):Boolean {
        val from=if(redo)redoStack else undoStack; val to=if(redo)undoStack else redoStack
        val old=from.removeLastOrNull()?:return false
        to.addLast(state());nodes.clear();nodes.addAll(old.nodes);selected=old.selected
        clearSelection();return true
    }
    fun clearSelection(){selectedVertices.clear();selectedEdges.clear();selectedFaces.clear()}
    private fun selectPolys(mesh:Mesh,ids:Set<Int>) {
        clearSelection()
        val polys=ids.map{mesh.polys[it]}.filter{it !in mesh.hidden}
        when(editMode) {
            "VERTEX"->polys.forEach{p->p.forEach{selectedVertices.add(it)}}
            "EDGE"->polys.forEach{p->p.indices.forEach{selectedEdges.add(Selection.key(p[it],p[(it+1)%p.size]))}}
            "FACE"->selectedFaces.addAll(mesh.faces.indices.filter{mesh.owner[it] in ids&&mesh.shown(it)})
        }
    }
    fun selectCommand(command:String,angle:Float=30f) {
        val mesh=selectedNode()?.mesh?:return
        when(command) {
            "Select All"->selectPolys(mesh,mesh.polys.indices.toSet())
            "Inverter"->when(editMode) {
                "VERTEX"->{val v=mesh.polys.filter{it !in mesh.hidden}.flatMap{it.toList()}.toSet()-selectedVertices;selectedVertices.clear();selectedVertices.addAll(v)}
                "EDGE"->{val e=mesh.edgeKeys()-selectedEdges;selectedEdges.clear();selectedEdges.addAll(e)}
                "FACE"->{val f=mesh.faces.indices.filter{it !in selectedFaces&&mesh.shown(it)};selectedFaces.clear();selectedFaces.addAll(f)}
            }
            "Conectados"->selectPolys(mesh,Selection.linked(mesh.polys,selectedComponentIds(mesh)))
            "Loop","Anel"->selectedEdges.toList().forEach{selectedEdges.addAll(if(command=="Loop")Selection.loop(mesh.polys,it) else Selection.ring(mesh.polys,it))}
            "Por ângulo"->if(editMode=="FACE")selectPolys(mesh,Selection.byAngle(mesh.core(),selectedFaces.map{mesh.owner[it]}.toSet(),angle))
            "Ocultar"->{
                val ids=selectedComponentIds(mesh)
                val hide=if(editMode=="FACE")selectedFaces.map{mesh.polys[mesh.owner[it]]} else mesh.polys.filter{p->p.any{it in ids}}
                mesh.hidden.addAll(hide);clearSelection()
            }
            "Revelar"->mesh.hidden.clear()
        }
    }

    fun changeEditMode(mode:String) {
        editMode=mode
        selectedVertices.clear(); selectedEdges.clear(); selectedFaces.clear()
    }
    fun setView(name:String) {
        when(name) {
            "Frente" -> { cameraYaw=0f; cameraPitch=0f }
            "Trás" -> { cameraYaw=180f; cameraPitch=0f }
            "Direita" -> { cameraYaw=90f; cameraPitch=0f }
            "Esquerda" -> { cameraYaw=-90f; cameraPitch=0f }
            "Topo" -> { cameraYaw=0f; cameraPitch=89.8f }
            "Base" -> { cameraYaw=0f; cameraPitch=-89.8f }
            "Livre" -> { cameraYaw=35f; cameraPitch=25f }
        }
    }
    fun toggleMirror(axis:Int) { mirrorAxis=if(mirrorAxis==axis)-1 else axis }
    fun renderMesh(mesh:Mesh):Mesh {
        if(mirrorAxis !in 0..2) return mesh
        val signature=31*mesh.vertices.hashCode()+mesh.polys.fold(1){h,p->31*h+p.contentHashCode()}
        val cached=mirrorCaches[mesh]
        if(cached!=null && cached.signature==signature && cached.axis==mirrorAxis &&
            cached.merge==mirrorMerge && cached.threshold==mirrorThreshold) return cached.mesh
        val half=MeshOps.bisectHalf(mesh,mirrorAxis)
        val copy=half.duplicate(mesh.name)
        val offset=copy.vertices.size
        copy.vertices.addAll(half.vertices.map { p -> when(mirrorAxis) {
            0 -> V3(-p.x,p.y,p.z); 1 -> V3(p.x,-p.y,p.z); else -> V3(p.x,p.y,-p.z)
        } })
        copy.polys.addAll(half.polys.map { p -> IntArray(p.size){p[p.size-1-it]+offset} })
        copy.changed()
        if(mirrorMerge) MeshOps.mergeByDistance(copy,mirrorThreshold)
        mirrorCaches[mesh]=MirrorCacheEntry(signature,mirrorAxis,mirrorMerge,mirrorThreshold,copy)
        if(mirrorCaches.size>64)mirrorCaches.clear()
        return copy
    }
    fun booleanWithPrevious(operation:Int):Boolean {
        booleanError=null
        if(selected !in nodes.indices) { booleanError="Nenhum objeto selecionado.";return false }
        val target=nodes[selected]
        val sourceIndex=(selected-1 downTo 0).firstOrNull { nodes[it].mesh!=null }
        if(sourceIndex==null){booleanError="Adicione outro sólido e selecione-o no Outliner.";return false}
        val source=nodes[sourceIndex]
        val sourceMesh=source.mesh
        val targetMesh=target.mesh
        if(sourceMesh==null||targetMesh==null){booleanError="Selecione dois objetos que contenham malhas.";return false}
        val a=renderMesh(sourceMesh).duplicate(source.name)
        val b=renderMesh(targetMesh).duplicate(target.name)
        fun bake(mesh:Mesh,index:Int) {
            val w=worldTransform(index);val pos=w.first;val rot=w.second;val scl=w.third
            mesh.vertices.forEachIndexed { i,p ->
                var x=p.x*scl.x;var y=p.y*scl.y;var z=p.z*scl.z
                val rx=Math.toRadians(rot.x.toDouble());val ry=Math.toRadians(rot.y.toDouble());val rz=Math.toRadians(rot.z.toDouble())
                var ny=y*cos(rx).toFloat()-z*sin(rx).toFloat();var nz=y*sin(rx).toFloat()+z*cos(rx).toFloat();y=ny;z=nz
                var nx=x*cos(ry).toFloat()+z*sin(ry).toFloat();nz=-x*sin(ry).toFloat()+z*cos(ry).toFloat();x=nx;z=nz
                nx=x*cos(rz).toFloat()-y*sin(rz).toFloat();ny=x*sin(rz).toFloat()+y*cos(rz).toFloat()
                mesh.vertices[i]=V3(nx+pos.x,ny+pos.y,nz+pos.z)
            }
        }
        bake(a,sourceIndex);bake(b,selected)
        // Weld duplicate importer vertices before manifold validation (e.g. UV sphere seams).
        MeshOps.mergeByDistance(a,1e-6f)
        MeshOps.mergeByDistance(b,1e-6f)
        fun closed(m:Mesh)=m.core().let{it.count(-1)==0&&it.count(-2)==0}
        if(!closed(a) || !closed(b)) {
            booleanError="A malha não é fechada/manifold. Corrija bordas abertas ou arestas não-manifold antes do Boolean."
            return false
        }
        val result=NativeBoolean.apply(a,b,operation)
        if(result==null) {
            booleanError="O kernel Manifold rejeitou a geometria (orientação, auto-interseção ou precisão)."
            return false
        }
        booleanError=null
        nodes[sourceIndex]=source.copy(mesh=result,position=V3(0f,0f,0f),rotation=V3(0f,0f,0f),scale=V3(1f,1f,1f),parent=-1)
        nodes.removeAt(selected)
        selected=sourceIndex
        selectedVertices.clear();selectedEdges.clear();selectedFaces.clear()
        return true
    }
    fun add(mesh:Mesh) { nodes.add(Node(mesh.name,mesh)); selected=nodes.lastIndex }
    fun addGroup(name:String) { nodes.add(Node(name,null));selected=nodes.lastIndex }
    fun selectedNode()=nodes.getOrNull(selected)
    fun move(x:Float,y:Float,z:Float) {
        if(editMode=="OBJECT"){selectedNode()?.let{it.position=it.position+V3(x,y,z)};return}
        val mesh=selectedNode()?.mesh ?: return
        val ids=mutableSetOf<Int>()
        when(editMode) {
            "VERTEX" -> ids.addAll(selectedVertices)
            "EDGE" -> selectedEdges.forEach { ids.add((it shr 32).toInt());ids.add(it.toInt()) }
            "FACE" -> selectedFaces.forEach { i->mesh.faces.getOrNull(i)?.let{ids.add(it.a);ids.add(it.b);ids.add(it.c)} }
        }
        ids.filter{it in mesh.vertices.indices}.forEach { i->mesh.vertices[i]=mesh.vertices[i]+V3(x,y,z) }
        mesh.changed()
    }
    private fun selectedComponentIds(mesh:Mesh):Set<Int> {
        val ids=mutableSetOf<Int>()
        when(editMode) {
            "VERTEX" -> ids.addAll(selectedVertices)
            "EDGE" -> selectedEdges.forEach { ids.add((it shr 32).toInt());ids.add(it.toInt()) }
            "FACE" -> selectedFaces.forEach { i->mesh.faces.getOrNull(i)?.let{ids.add(it.a);ids.add(it.b);ids.add(it.c)} }
        }
        return ids.filter{it in mesh.vertices.indices}.toSet()
    }
    private fun transformComponents(transform:(V3)->V3):Boolean {
        val mesh=selectedNode()?.mesh ?: return false
        val ids=selectedComponentIds(mesh)
        if(ids.isEmpty())return false
        val center=V3(ids.map{mesh.vertices[it].x}.average().toFloat(),ids.map{mesh.vertices[it].y}.average().toFloat(),ids.map{mesh.vertices[it].z}.average().toFloat())
        ids.forEach { i->mesh.vertices[i]=transform(mesh.vertices[i]-center)+center }
        mesh.changed()
        return true
    }
    fun rotate(x:Float,y:Float,z:Float) {
        if(editMode=="OBJECT"){selectedNode()?.let{it.rotation=it.rotation+V3(x,y,z)};return}
        val rx=Math.toRadians(x.toDouble());val ry=Math.toRadians(y.toDouble());val rz=Math.toRadians(z.toDouble())
        transformComponents { p->
            var xx=p.x;var yy=p.y;var zz=p.z
            val y1=yy*cos(rx).toFloat()-zz*sin(rx).toFloat();val z1=yy*sin(rx).toFloat()+zz*cos(rx).toFloat();yy=y1;zz=z1
            val x2=xx*cos(ry).toFloat()+zz*sin(ry).toFloat();val z2=-xx*sin(ry).toFloat()+zz*cos(ry).toFloat();xx=x2;zz=z2
            val x3=xx*cos(rz).toFloat()-yy*sin(rz).toFloat();val y3=xx*sin(rz).toFloat()+yy*cos(rz).toFloat()
            V3(x3,y3,zz)
        }
    }
    fun scale(x:Float,y:Float,z:Float) {
        if(editMode=="OBJECT"){selectedNode()?.let{it.scale=V3(it.scale.x*x,it.scale.y*y,it.scale.z*z)};return}
        transformComponents { p->V3(p.x*x,p.y*y,p.z*z) }
    }
    fun mirror(axis:Int) { toggleMirror(axis) }
    fun extrude() { selectedNode()?.mesh?.let { MeshOps.extrudeFace(it,it.faces.lastIndex,.35f) } }
    fun groupSelected() {
        val n=selectedNode() ?: return
        if(n.parent>=0)return
        val childIndex=selected
        val g=Node("Group ${nodes.count{it.name.startsWith("Group") }+1}",null)
        nodes.add(g); val gi=nodes.lastIndex
        g.children.add(childIndex)
        nodes[gi]=g
        nodes[childIndex]=n.copy(parent=gi)
        selected=gi
    }
    fun joinSelectedWithPrevious():Boolean {
        if(selected !in nodes.indices)return false
        val target=nodes[selected]; if(target.mesh==null)return false
        val otherIndex=(selected-1 downTo 0).firstOrNull{nodes[it].mesh!=null}?:return false
        val other=nodes[otherIndex]
        val joined=MeshOps.join(other.mesh!!,target.mesh!!,other.name+" + "+target.name)
        nodes[otherIndex]=other.copy(mesh=joined)
        nodes.removeAt(selected); if(selected>otherIndex)selected--
        return true
    }
    fun worldTransform(index:Int):Triple<V3,V3,V3> {
        val n=nodes[index]
        var p=n.position.copyV();var r=n.rotation.copyV();var s=n.scale.copyV()
        var parent=n.parent;var depth=0
        while(parent in nodes.indices && depth++<nodes.size) {
            val q=nodes[parent]
            p=V3(p.x*q.scale.x+q.position.x,p.y*q.scale.y+q.position.y,p.z*q.scale.z+q.position.z)
            r=r+q.rotation;s=V3(s.x*q.scale.x,s.y*q.scale.y,s.z*q.scale.z);parent=q.parent
        }
        return Triple(p,r,s)
    }
}

class Viewport(context:android.content.Context,val scene:Scene):GLSurfaceView(context),GLSurfaceView.Renderer {
    private var program=0; private val mvp=FloatArray(16);private val view=FloatArray(16);private val proj=FloatArray(16)
    private data class MeshBuffer(val signature:Int,val buffer:FloatBuffer,val count:Int)
    private val meshBuffers=java.util.IdentityHashMap<Mesh,MeshBuffer>()
    private var gridBuffer:FloatBuffer?=null
    private var lastX=0f;private var lastY=0f;private var downX=0f;private var downY=0f
    private var moved=false;private var pinch=0f;private var tapX=-99f;private var tapY=-99f
    init { setEGLContextClientVersion(2);setRenderer(this);renderMode=RENDERMODE_CONTINUOUSLY }
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
        GLES20.glClearColor(.105f,.12f,.15f,1f);GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        val vs="attribute vec3 aPos; uniform mat4 uMvp; uniform float uPointSize; void main(){gl_Position=uMvp*vec4(aPos,1.0);gl_PointSize=uPointSize;}"
        val fs="precision mediump float; uniform vec4 uColor; void main(){gl_FragColor=uColor;}"
        val v=shader(GLES20.GL_VERTEX_SHADER,vs);val f=shader(GLES20.GL_FRAGMENT_SHADER,fs)
        program=GLES20.glCreateProgram();GLES20.glAttachShader(program,v);GLES20.glAttachShader(program,f);GLES20.glLinkProgram(program)
    }
    private fun shader(type:Int,src:String):Int { val s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,src);GLES20.glCompileShader(s);return s }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) { GLES20.glViewport(0,0,w,h);Matrix.perspectiveM(proj,0,45f,w.toFloat()/h.coerceAtLeast(1),.1f,100f) }
    override fun onDrawFrame(gl:GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val yaw=Math.toRadians(scene.cameraYaw.toDouble());val pitch=Math.toRadians(scene.cameraPitch.toDouble())
        val eyeX=(scene.distance*cos(pitch)*sin(yaw)).toFloat();val eyeY=(scene.distance*sin(pitch)).toFloat();val eyeZ=(scene.distance*cos(pitch)*cos(yaw)).toFloat()
        Matrix.setLookAtM(view,0,eyeX,eyeY,eyeZ,0f,0f,0f,0f,1f,0f)
        GLES20.glUseProgram(program)
        scene.nodes.forEachIndexed { index,node -> val sourceMesh=node.mesh ?: return@forEachIndexed
            val mesh=scene.renderMesh(sourceMesh)
            val signature=31*(31*mesh.vertices.hashCode()+mesh.faces.hashCode())+mesh.hidden.hashCode()
            var cached=meshBuffers[mesh]
            if(cached==null || cached.signature!=signature) {
                val data=FloatArray(mesh.faces.size*9);var cursor=0
                mesh.faces.forEachIndexed { t,face -> if(mesh.shown(t))listOf(face.a,face.b,face.c).forEach { i ->
                    val p=mesh.vertices[i];data[cursor++]=p.x;data[cursor++]=p.y;data[cursor++]=p.z
                } }
                val buffer=ByteBuffer.allocateDirect(data.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                buffer.put(data).position(0)
                cached=MeshBuffer(signature,buffer,cursor/3)
                meshBuffers[mesh]=cached!!
                if(meshBuffers.size>64)meshBuffers.clear()
            }
            if(cached.count==0)return@forEachIndexed
            val model=FloatArray(16);Matrix.setIdentityM(model,0)
            val world=scene.worldTransform(index);val pos=world.first;val rot=world.second;val scl=world.third
            Matrix.translateM(model,0,pos.x,pos.y,pos.z)
            Matrix.rotateM(model,0,rot.x,1f,0f,0f);Matrix.rotateM(model,0,rot.y,0f,1f,0f);Matrix.rotateM(model,0,rot.z,0f,0f,1f)
            Matrix.scaleM(model,0,scl.x,scl.y,scl.z)
            val vp=FloatArray(16);Matrix.multiplyMM(vp,0,view,0,model,0);Matrix.multiplyMM(mvp,0,proj,0,vp,0)
            val buf=cached.buffer
            val loc=GLES20.glGetAttribLocation(program,"aPos");GLES20.glEnableVertexAttribArray(loc);GLES20.glVertexAttribPointer(loc,3,GLES20.GL_FLOAT,false,0,buf)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"uMvp"),1,false,mvp,0)
            val c=if(index==scene.selected)floatArrayOf(.95f,.55f,.18f,1f) else floatArrayOf(.42f,.68f,.78f,1f)
            GLES20.glUniform4fv(GLES20.glGetUniformLocation(program,"uColor"),1,c,0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,cached.count);GLES20.glDisableVertexAttribArray(loc)
            if(index==scene.selected && scene.editMode!="OBJECT") drawSelection(sourceMesh,model)
        }
        drawGrid()
        drawBox()
    }
    private fun drawSelection(mesh:Mesh,model:FloatArray) {
        val m=FloatArray(16);val vp=FloatArray(16)
        Matrix.multiplyMM(m,0,view,0,model,0);Matrix.multiplyMM(vp,0,proj,0,m,0)
        val loc=GLES20.glGetAttribLocation(program,"aPos")
        fun drawData(data:List<Float>,primitive:Int,color:FloatArray,count:Int,pointSize:Float?=null) {
            if(data.isEmpty())return
            val b=ByteBuffer.allocateDirect(data.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            b.put(data.toFloatArray()).position(0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"uMvp"),1,false,vp,0)
            GLES20.glUniform4fv(GLES20.glGetUniformLocation(program,"uColor"),1,color,0)
            GLES20.glEnableVertexAttribArray(loc)
            GLES20.glVertexAttribPointer(loc,3,GLES20.GL_FLOAT,false,0,b)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program,"uPointSize"),pointSize ?: 1f)
            GLES20.glDrawArrays(primitive,0,count)
            GLES20.glDisableVertexAttribArray(loc)
        }
        fun reflected(p:V3)=when(scene.mirrorAxis){0->V3(-p.x,p.y,p.z);1->V3(p.x,-p.y,p.z);2->V3(p.x,p.y,-p.z);else->p}
        val allEdges=linkedSetOf<Long>()
        mesh.edgeKeys().forEach { k ->
            val pa=mesh.vertices[(k shr 32).toInt()];val pb=mesh.vertices[k.toInt()]
            val c=when(scene.mirrorAxis){0->pa.x+pb.x;1->pa.y+pb.y;2->pa.z+pb.z;else->0f}
            if(c>=-0.0002f)allEdges.add(k)
        }
        val wireData=mutableListOf<Float>()
        allEdges.forEach { key ->
            val a=(key shr 32).toInt();val b=key.toInt()
            val p=mesh.vertices[a];val q=mesh.vertices[b]
            wireData.addAll(listOf(p.x,p.y,p.z,q.x,q.y,q.z))
            if(scene.mirrorAxis in 0..2){val rp=reflected(p);val rq=reflected(q);wireData.addAll(listOf(rp.x,rp.y,rp.z,rq.x,rq.y,rq.z))}
        }
        drawData(wireData,GLES20.GL_LINES,floatArrayOf(.10f,.12f,.15f,1f),wireData.size/3)
        val vertexData=mutableListOf<Float>()
        val visible=mesh.polys.filter{it !in mesh.hidden}.flatMap{it.toList()}.toHashSet()
        mesh.vertices.forEachIndexed { i,p ->
            if(i !in visible)return@forEachIndexed
            if(scene.mirrorAxis in 0..2) {
                val axis=when(scene.mirrorAxis){0->p.x;1->p.y;else->p.z}
                if(axis < -0.0001f)return@forEachIndexed
            }
            vertexData.addAll(listOf(p.x,p.y,p.z))
            if(scene.mirrorAxis in 0..2){val q=reflected(p);vertexData.addAll(listOf(q.x,q.y,q.z))}
        }
        drawData(vertexData,GLES20.GL_POINTS,floatArrayOf(.72f,.78f,.84f,1f),vertexData.size/3,5f)
        val selectedVertexData=mutableListOf<Float>()
        scene.selectedVertices.filter{it in mesh.vertices.indices}.forEach { val p=mesh.vertices[it]
            selectedVertexData.addAll(listOf(p.x,p.y,p.z))
            if(scene.mirrorAxis in 0..2){val q=reflected(p);selectedVertexData.addAll(listOf(q.x,q.y,q.z))}
        }
        drawData(selectedVertexData,GLES20.GL_POINTS,floatArrayOf(1f,.72f,.12f,1f),selectedVertexData.size/3,16f)
        val edgeData=mutableListOf<Float>()
        scene.selectedEdges.forEach { key ->
            val a=(key shr 32).toInt();val b=key.toInt()
            if(a in mesh.vertices.indices&&b in mesh.vertices.indices) {
                val p=mesh.vertices[a];val q=mesh.vertices[b]
                edgeData.addAll(listOf(p.x,p.y,p.z,q.x,q.y,q.z))
                if(scene.mirrorAxis in 0..2){val rp=reflected(p);val rq=reflected(q);edgeData.addAll(listOf(rp.x,rp.y,rp.z,rq.x,rq.y,rq.z))}
            }
        }
        drawData(edgeData,GLES20.GL_LINES,floatArrayOf(1f,.55f,.08f,1f),edgeData.size/3)
        val faceData=mutableListOf<Float>()
        scene.selectedFaces.forEach { fi->mesh.faces.getOrNull(fi)?.let { f ->
            if(scene.mirrorAxis in 0..2) {
                val c=listOf(mesh.vertices[f.a],mesh.vertices[f.b],mesh.vertices[f.c])
                    .map{when(scene.mirrorAxis){0->it.x;1->it.y;else->it.z}}.average().toFloat()
                if(c < -0.0001f)return@let
            }
            listOf(f.a,f.b,f.c).forEach { i->val p=mesh.vertices[i];faceData.addAll(listOf(p.x,p.y,p.z)) }
            if(scene.mirrorAxis in 0..2)listOf(f.c,f.b,f.a).forEach { i->val p=reflected(mesh.vertices[i]);faceData.addAll(listOf(p.x,p.y,p.z))}
        } }
        drawData(faceData,GLES20.GL_TRIANGLES,floatArrayOf(1f,.48f,.08f,.45f),faceData.size/3)
    }
    private data class ScreenPoint(val x:Float,val y:Float,val z:Float)
    private var cycle=0
    private var boxRect:FloatArray?=null
    private fun projector():((V3)->ScreenPoint?) {
        val model=FloatArray(16);Matrix.setIdentityM(model,0)
        val (pos,rot,scl)=scene.worldTransform(scene.selected)
        Matrix.translateM(model,0,pos.x,pos.y,pos.z)
        Matrix.rotateM(model,0,rot.x,1f,0f,0f);Matrix.rotateM(model,0,rot.y,0f,1f,0f);Matrix.rotateM(model,0,rot.z,0f,0f,1f)
        Matrix.scaleM(model,0,scl.x,scl.y,scl.z)
        val vm=FloatArray(16);val m=FloatArray(16)
        Matrix.multiplyMM(vm,0,view,0,model,0);Matrix.multiplyMM(m,0,proj,0,vm,0)
        return { p->
            val o=FloatArray(4);Matrix.multiplyMV(o,0,m,0,floatArrayOf(p.x,p.y,p.z,1f),0)
            if(o[3]<=0.0001f)null else ScreenPoint((o[0]/o[3]+1f)*width*.5f,(1f-o[1]/o[3])*height*.5f,o[2]/o[3])
        }
    }
    private fun variants(p:V3)=when(scene.mirrorAxis){0->listOf(p,V3(-p.x,p.y,p.z));1->listOf(p,V3(p.x,-p.y,p.z));2->listOf(p,V3(p.x,p.y,-p.z));else->listOf(p)}
    /** Elementos do modo atual, cada um como lista de vértices. */
    private fun elements(mesh:Mesh):List<Pair<Any,IntArray>> = when(scene.editMode) {
        "VERTEX"->mesh.polys.filter{it !in mesh.hidden}.flatMap{it.toList()}.distinct().map{it to intArrayOf(it)}
        "EDGE"->mesh.edgeKeys().map{it to intArrayOf((it shr 32).toInt(),it.toInt())}
        else->mesh.polys.indices.filter{mesh.polys[it] !in mesh.hidden}.map{it to mesh.polys[it]}
    }
    private fun apply(mesh:Mesh,hits:List<Any>,toggle:Boolean) {
        if(!scene.multi)scene.clearSelection()
        hits.forEach { h->
            when(scene.editMode) {
                "VERTEX"->{val v=h as Int;if(!toggle||!scene.selectedVertices.remove(v))scene.selectedVertices.add(v)}
                "EDGE"->{val e=h as Long;if(!toggle||!scene.selectedEdges.remove(e))scene.selectedEdges.add(e)}
                else->{val t=mesh.faces.indices.filter{mesh.owner[it]==h}
                    if(toggle&&scene.selectedFaces.containsAll(t))scene.selectedFaces.removeAll(t.toSet()) else scene.selectedFaces.addAll(t)}
            }
        }
    }
    private fun segment(x:Float,y:Float,a:ScreenPoint,b:ScreenPoint):Float {
        val dx=b.x-a.x;val dy=b.y-a.y
        val t=(((x-a.x)*dx+(y-a.y)*dy)/(dx*dx+dy*dy).coerceAtLeast(.0001f)).coerceIn(0f,1f)
        return hypot(x-a.x-t*dx,y-a.y-t*dy)
    }
    /** Tocar de novo no mesmo ponto alcança o elemento de trás. */
    private fun pickAt(x:Float,y:Float,repeat:Boolean) {
        val mesh=scene.selectedNode()?.mesh?:return
        val project=projector()
        val found=mutableListOf<Triple<Any,Int,Float>>()
        for((id,ids) in elements(mesh)) for(side in 0 until variants(mesh.vertices[ids[0]]).size) {
            val s=ids.map{project(variants(mesh.vertices[it])[side])}.filterNotNull()
            if(s.size!=ids.size)continue
            val z=s.map{it.z}.average().toFloat()
            if(ids.size<3) {
                val d=if(ids.size==1)hypot(s[0].x-x,s[0].y-y) else segment(x,y,s[0],s[1])
                if(d<30f)found.add(Triple(id,(d/12f).toInt(),z))
            } else {
                var inside=false
                for(i in s.indices){val a=s[i];val b=s[(i+1)%s.size]
                    if((a.y>y)!=(b.y>y)&&x<(b.x-a.x)*(y-a.y)/(b.y-a.y)+a.x)inside=!inside}
                if(inside)found.add(Triple(id,0,z))
            }
        }
        val order=found.sortedWith(compareBy({it.second},{it.third})).map{it.first}.distinct()
        cycle=if(repeat)cycle+1 else 0
        if(order.isEmpty()){if(!scene.multi)scene.clearSelection()} else {
            val hit=order[cycle%order.size]
            apply(mesh,listOf(hit),scene.multi)
        }
        requestRender()
    }
    /** Box select atravessa a malha, incluindo o que está atrás. */
    private fun pickBox(r:FloatArray) {
        val mesh=scene.selectedNode()?.mesh?:return
        val project=projector()
        val xs=min(r[0],r[2])..max(r[0],r[2]);val ys=min(r[1],r[3])..max(r[1],r[3])
        apply(mesh,elements(mesh).filter{(_,ids)->(0 until variants(mesh.vertices[ids[0]]).size).any{side->
            ids.all{val p=project(variants(mesh.vertices[it])[side]);p!=null&&p.x in xs&&p.y in ys}}}.map{it.first},false)
    }
    private fun drawBox() {
        val r=boxRect?:return
        fun nx(v:Float)=v/width*2f-1f
        fun ny(v:Float)=1f-v/height*2f
        val data=floatArrayOf(nx(r[0]),ny(r[1]),0f,nx(r[2]),ny(r[1]),0f,nx(r[2]),ny(r[3]),0f,nx(r[0]),ny(r[3]),0f)
        val b=ByteBuffer.allocateDirect(data.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();b.put(data).position(0)
        val id=FloatArray(16);Matrix.setIdentityM(id,0)
        val loc=GLES20.glGetAttribLocation(program,"aPos");GLES20.glEnableVertexAttribArray(loc);GLES20.glVertexAttribPointer(loc,3,GLES20.GL_FLOAT,false,0,b)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"uMvp"),1,false,id,0)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program,"uColor"),1f,1f,1f,1f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glDrawArrays(GLES20.GL_LINE_LOOP,0,4);GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisableVertexAttribArray(loc)
    }
    private fun drawGrid() {
        val data=mutableListOf<Float>()
        for(i in -10..10){data.add(i.toFloat());data.add(0f);data.add(-10f);data.add(i.toFloat());data.add(0f);data.add(10f)
            data.add(-10f);data.add(0f);data.add(i.toFloat());data.add(10f);data.add(0f);data.add(i.toFloat())}
        var b=gridBuffer
        if(b==null) { b=ByteBuffer.allocateDirect(data.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();b.put(data.toFloatArray()).position(0);gridBuffer=b }
        b.position(0)
        val loc=GLES20.glGetAttribLocation(program,"aPos");GLES20.glEnableVertexAttribArray(loc);GLES20.glVertexAttribPointer(loc,3,GLES20.GL_FLOAT,false,0,b)
        val id=FloatArray(16);Matrix.setIdentityM(id,0);val vp=FloatArray(16);Matrix.multiplyMM(vp,0,view,0,id,0);Matrix.multiplyMM(mvp,0,proj,0,vp,0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"uMvp"),1,false,mvp,0);GLES20.glUniform4f(GLES20.glGetUniformLocation(program,"uColor"),.25f,.29f,.33f,1f)
        GLES20.glDrawArrays(GLES20.GL_LINES,0,data.size/3);GLES20.glDisableVertexAttribArray(loc)
    }
    override fun onTouchEvent(e:android.view.MotionEvent):Boolean {
        if(e.pointerCount==2){val dx=e.getX(0)-e.getX(1);val dy=e.getY(0)-e.getY(1);val d=kotlin.math.sqrt((dx*dx+dy*dy).toDouble()).toFloat()
            if(e.actionMasked==android.view.MotionEvent.ACTION_MOVE && pinch>0)scene.distance=(scene.distance-(d-pinch)*.012f).coerceIn(1.2f,30f)
            pinch=d;boxRect=null;moved=true;requestRender();return true
        }
        when(e.actionMasked){android.view.MotionEvent.ACTION_DOWN->{lastX=e.x;lastY=e.y;downX=e.x;downY=e.y;moved=false}
            android.view.MotionEvent.ACTION_MOVE->if(scene.box&&scene.editMode!="OBJECT"){if(kotlin.math.abs(e.x-downX)+kotlin.math.abs(e.y-downY)>10f){moved=true;boxRect=floatArrayOf(downX,downY,e.x,e.y);requestRender()}} else {if(kotlin.math.abs(e.x-downX)+kotlin.math.abs(e.y-downY)>10f)moved=true
                scene.cameraYaw+=(e.x-lastX)*.45f;scene.cameraPitch=(scene.cameraPitch+(e.y-lastY)*.45f).coerceIn(-89.8f,89.8f);lastX=e.x;lastY=e.y;requestRender()}
            android.view.MotionEvent.ACTION_UP->{pinch=0f
                boxRect?.let{pickBox(it);boxRect=null;requestRender()}
                if(!moved&&scene.editMode!="OBJECT"){pickAt(e.x,e.y,hypot(e.x-tapX,e.y-tapY)<20f);tapX=e.x;tapY=e.y}}}
        return true
    }
}
