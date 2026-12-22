package com.nandox.polyforge

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.*
import android.widget.*
import android.content.Intent
import android.graphics.Color
import android.graphics.BitmapFactory

class MainActivity:Activity() {
    private lateinit var scene:Scene; private lateinit var viewport:Viewport; private lateinit var hierarchy:LinearLayout
    private lateinit var status:TextView
    private lateinit var referenceImage:ImageView
    override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState)
        scene=Scene();scene.add(Primitives.cube())
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(28,31,38))}
        val top=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(10,6,10,6)}
        top.addView(label("POLYFORGE",18f,Color.WHITE),LinearLayout.LayoutParams(0,48,1f))
        top.addView(action("Undo"){scene.undo();refresh()});top.addView(action("Redo"){scene.undo(true);refresh()})
        top.addView(action("Importar"){pickModel()});top.addView(action("Imagem"){pickImage()})
        root.addView(top)
        val body=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        viewport=Viewport(this,scene)
        val viewportFrame=FrameLayout(this)
        viewportFrame.addView(viewport,FrameLayout.LayoutParams(-1,-1))
        referenceImage=ImageView(this).apply{alpha=.42f;scaleType=ImageView.ScaleType.FIT_CENTER;visibility=View.GONE}
        viewportFrame.addView(referenceImage,FrameLayout.LayoutParams(-1,-1))
        body.addView(viewportFrame,LinearLayout.LayoutParams(0,-1,1f).apply{width=0;height=-1;weight=1f})
        val side=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(7,7,7,7);setBackgroundColor(Color.rgb(37,41,49))}
        side.addView(label("OUTLINER / CENA",12f,Color.LTGRAY))
        hierarchy=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        side.addView(ScrollView(this).apply{addView(hierarchy)},LinearLayout.LayoutParams(150,0,1f))
        side.addView(label("EDIT MODE",12f,Color.LTGRAY))
        listOf("OBJECT","VERTEX","EDGE","FACE").forEach { mode ->
            side.addView(action(mode){scene.changeEditMode(mode);status.text="Modo: $mode • toque no viewport para selecionar";viewport.requestRender()})
        }
        listOf("Select All","Inverter","Conectados","Loop","Anel","Por ângulo","Ocultar","Revelar").forEach { c->
            side.addView(action(c){
                if(c=="Ocultar"||c=="Revelar")scene.push()
                if(c=="Por ângulo")numberDialog("Ângulo máximo",30,false){v->scene.selectCommand(c,v.toFloat())}
                else{scene.selectCommand(c);viewport.requestRender()}
            })
        }
        side.addView(action("Seleção múltipla"){scene.multi=!scene.multi;status.text="Seleção múltipla: ${if(scene.multi)"ligada" else "desligada"}"})
        side.addView(action("Box Select"){scene.box=!scene.box;status.text=if(scene.box)"Arraste para selecionar em caixa" else "Arraste para orbitar"})
        side.addView(action("Deselect"){scene.selectedVertices.clear();scene.selectedEdges.clear();scene.selectedFaces.clear();viewport.requestRender()})
        side.addView(label("MIRROR MODIFIER",12f,Color.LTGRAY))
        listOf("Mirror X","Mirror Y","Mirror Z").forEach { axis ->
            side.addView(action(axis){val a=when(axis){"Mirror X"->0;"Mirror Y"->1;else->2};scene.toggleMirror(a);status.text=if(scene.mirrorAxis==a)"Mirror $axis ativo • edição refletida em tempo real" else "Mirror desativado";refresh()})
        }
        side.addView(action("Mirror Merge"){scene.mirrorMerge=!scene.mirrorMerge;status.text="Mirror merge: ${scene.mirrorMerge}";refresh()})
        side.addView(label("OBJECT / MESH",12f,Color.LTGRAY))
        listOf("Mover","Girar","Escalar","Extrudar",
            "Agrupar","Join","Subdivide / Cuts","Smooth","Low Poly","Bevel (topológico)","Inset","Loop Cut",
            "Bridge Edge Loops","Merge by Distance","Merge at Center","Boolean Union","Boolean Difference","Boolean Intersect","Pivot no centro").forEach { text->
            side.addView(action(text){operate(text)})
        }
        body.addView(ScrollView(this).apply{addView(side)},LinearLayout.LayoutParams(170,-1))
        root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        val tools=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER;setPadding(4,4,4,4)}
        listOf("Cubo","Plano","Triângulo","Esfera","Frente","Trás","Direita","Esquerda","Topo","Base","Livre").forEach { t->tools.addView(action(t){tool(t)},LinearLayout.LayoutParams(76,44)) }
        root.addView(HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;addView(tools)},LinearLayout.LayoutParams(-1,52))
        status=label("Pronto • arraste para orbitar • pinça para zoom",12f,Color.LTGRAY);root.addView(status)
        setContentView(root);refresh()
    }
    private fun label(s:String,size:Float,color:Int)=TextView(this).apply{text=s;textSize=size;setTextColor(color);gravity=Gravity.CENTER_VERTICAL}
    private fun action(s:String,fn:()->Unit)=Button(this).apply{text=s;textSize=10f;isAllCaps=false;setPadding(4,0,4,0);setOnClickListener{fn()}}
    private fun refresh(){hierarchy.removeAllViews();scene.nodes.forEachIndexed{i,n->hierarchy.addView(Button(this).apply{text=(if(i==scene.selected)"▸ " else "  ")+n.name;textSize=11f;isAllCaps=false;setOnClickListener{scene.selected=i;refresh();viewport.requestRender()}})};viewport.requestRender()}
    private fun operate(s:String){val n=scene.selectedNode()
        if(s !in listOf("Mover","Girar","Escalar","Subdivide / Cuts","Smooth","Inset","Loop Cut","Low Poly","Bevel (topológico)"))scene.push()
        when(s){
        "Mover"->dialog3("Mover (unidades)"){x,y,z->scene.move(x,y,z)}
        "Girar"->dialog3("Girar (graus)"){x,y,z->scene.rotate(x,y,z)}
        "Escalar"->dialog3("Escala (multiplicador)"){x,y,z->scene.scale(x,y,z)}
        "Extrudar"->{
            val mesh=n?.mesh
            val face=scene.selectedFaces.firstOrNull()
            val ok=if(mesh!=null&&face!=null)MeshOps.extrudeFace(mesh,face,.35f) else {scene.extrude();true}
            status.text=if(ok)"Extrusão aplicada" else "Selecione uma face válida"
        }
        "Agrupar"->scene.groupSelected()
        "Join"->{if(!scene.joinSelectedWithPrevious())status.text="Selecione um mesh; Join combina com o mesh anterior no Outliner"}
        "Subdivide / Cuts"->numberDialog("Number of Cuts (1–4)",1){v->n?.mesh?.let{MeshOps.subdivide(it,v,0f)}}
        "Smooth"->numberDialog("Suavização (cuts)",2){v->n?.mesh?.let{MeshOps.subdivide(it,v,.32f)}}
        "Low Poly"->{status.text="Use menos Cuts na subdivisão para manter a malha low-poly; limpeza por distância está em Merge by Distance"}
        "Bevel (topológico)"->AlertDialog.Builder(this).setTitle("Bevel topológico")
            .setMessage("A versão atual ainda usa malhas trianguladas e não possui um operador de bevel por aresta com suporte a cantos, segmentos e miters como o BMesh do Blender. Não vou chamar o bevel aproximado antigo de bevel real. O operador será implementado depois da camada Half-Edge.")
            .setPositiveButton("Entendi",null).show()
        "Inset"->numberDialog("Inset • quantidade (1–90)",15){v->n?.mesh?.let{MeshOps.inset(it,v/100f)}}
        "Loop Cut"->{
            val edge=scene.selectedEdges.firstOrNull()
            if(edge==null){status.text="Entre em EDGE mode e selecione uma aresta de uma superfície quad"}
            else numberDialog("Number of Cuts (1–16)",1){v->
                val ok=n?.mesh?.let{MeshOps.loopCut(it,edge,v)}?:false
                status.text=if(ok)"Loop cut aplicado ao edge loop reconstruído" else "Não foi possível reconstruir um loop quad a partir dessa aresta"
            }
        }
        "Bridge Edge Loops"->{val ok=n?.mesh?.let{MeshOps.bridgeBoundaryLoops(it)}?:false;status.text=if(ok)"Bridge criado entre dois loops de borda" else "Não foram encontrados dois loops de borda válidos"}
        "Merge by Distance"->{n?.mesh?.let{MeshOps.mergeByDistance(it)};status.text="Vértices sobrepostos mesclados"}
        "Merge at Center"->{n?.mesh?.let{mesh->
            val ids=when(scene.editMode) {
                "VERTEX"->scene.selectedVertices.toSet()
                "EDGE"->scene.selectedEdges.flatMap{listOf((it shr 32).toInt(),it.toInt())}.toSet()
                "FACE"->scene.selectedFaces.flatMap{mesh.faces.getOrNull(it)?.let{f->listOf(f.a,f.b,f.c)}?: emptyList()}.toSet()
                else->mesh.vertices.indices.toSet()
            }
            MeshOps.mergeAtCenter(mesh,ids)
        };status.text="Vértices selecionados mesclados no centro"}
        "Boolean Union"->runBoolean(0)
        "Boolean Difference"->runBoolean(1)
        "Boolean Intersect"->runBoolean(2)
        "Pivot no centro"->n?.mesh?.let{m->if(m.vertices.isNotEmpty()){val c=V3(m.vertices.map{it.x}.average().toFloat(),m.vertices.map{it.y}.average().toFloat(),m.vertices.map{it.z}.average().toFloat());m.vertices.forEach{it.x-=c.x;it.y-=c.y;it.z-=c.z};m.pivot=c;status.text="Pivot central recalculado"}}
    };refresh()}
    private fun runBoolean(operation:Int) {
        val ok=scene.booleanWithPrevious(operation)
        status.text=if(ok) "Boolean concluído pelo kernel Manifold3D" else
            "Boolean falhou: ${scene.booleanError ?: NativeBoolean.error().orEmpty()}"
        refresh()
    }
    private fun numberDialog(title:String,initial:Int,edit:Boolean=true,done:(Int)->Unit){
        val field=EditText(this).apply{setText(initial.toString());inputType=android.text.InputType.TYPE_CLASS_NUMBER}
        AlertDialog.Builder(this).setTitle(title).setView(field).setNegativeButton("Cancelar",null)
            .setPositiveButton("Aplicar"){_,_->if(edit)scene.push();done(field.text.toString().toIntOrNull()?:initial);refresh()}.show()
    }
    private fun dialog3(title:String,done:(Float,Float,Float)->Unit){val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val fields=(0..2).map{EditText(this).apply{hint=listOf("X","Y","Z")[it];setSingleLine();inputType= android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED}}
        fields.forEach{box.addView(it)};AlertDialog.Builder(this).setTitle(title).setView(box).setNegativeButton("Cancelar",null).setPositiveButton("Aplicar"){_,_->scene.push();done(fields[0].text.toString().toFloatOrNull()?:0f,fields[1].text.toString().toFloatOrNull()?:0f,fields[2].text.toString().toFloatOrNull()?:0f);refresh()}.show()
    }
    private fun tool(t:String){if(t in listOf("Cubo","Plano","Triângulo","Esfera"))scene.push();when(t){"Cubo"->scene.add(Primitives.cube("Cube ${scene.nodes.size}"));"Plano"->scene.add(Primitives.plane("Plane ${scene.nodes.size}"));"Triângulo"->scene.add(Primitives.triangle("Triangle ${scene.nodes.size}"));"Esfera"->scene.add(Primitives.uvSphere("Sphere ${scene.nodes.size}"))
        "Frente","Trás","Direita","Esquerda","Topo","Base","Livre"->scene.setView(t)}
        refresh()
    }
    private fun pickModel(){val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("model/gltf-binary","model/gltf+json","application/octet-stream"))};startActivityForResult(i,10)}
    private fun pickImage(){val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="image/*";addCategory(Intent.CATEGORY_OPENABLE)};startActivityForResult(i,11)}
    @Deprecated("legacy callback")
    override fun onActivityResult(req:Int,res:Int,data:Intent?){super.onActivityResult(req,res,data);if(res!=RESULT_OK)return;val uri=data?.data?:return
        if(req==10){scene.push();status.text=ModelImporter.import(this,uri,scene);refresh()}
        if(req==11){
            try {
                contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val bmp=contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it)}
                if(bmp!=null){referenceImage.setImageBitmap(bmp);referenceImage.visibility=View.VISIBLE;status.text="Imagem de referência visível sobre o viewport • ${bmp.width}×${bmp.height}"}
                else status.text="Não foi possível decodificar a imagem"
            } catch(t:Throwable){status.text="Falha ao abrir imagem: ${t.message}"}
        }
    }
}
