package com.nandox.polyforge

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

object ModelImporter {
    fun import(context:Context,uri:Uri,scene:Scene):String {
        val name=uri.lastPathSegment?.substringAfterLast('/') ?: "Import"
        val ext=name.substringAfterLast('.', "").lowercase()
        return try {
            when(ext) {
                "glb" -> { val bytes=context.contentResolver.openInputStream(uri)!!.use{it.readBytes()}
                    val bb=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    require(bb.int==0x46546C67){"GLB inválido"};bb.int;val len=bb.int
                    val chunkLen=bb.int;val chunkType=bb.int
                    require(chunkType==0x4E4F534A){"Chunk JSON ausente"}
                    val json=ByteArray(chunkLen);bb.get(json);val root=JSONObject(String(json))
                    val jsonEnd=bb.position()
                    var binStart=jsonEnd
                    if(bb.remaining()>=8) { val binLen=bb.int; val binType=bb.int
                        if(binType==0x004E4942 && binLen>0) binStart=bb.position()
                    }
                    importGltfJson(root,bytes,binStart,scene); "GLB importado (geometria POSITION/índices)"
                }
                "gltf" -> { val json=context.contentResolver.openInputStream(uri)!!.bufferedReader().use{it.readText()}
                    val root=JSONObject(json)
                    val buffers=root.optJSONArray("buffers")
                    var binary:ByteArray?=null
                    if(buffers!=null && buffers.length()>0) {
                        val bufferUri=buffers.getJSONObject(0).optString("uri","")
                        if(bufferUri.startsWith("data:") && bufferUri.contains(",")) {
                            val payload=bufferUri.substringAfter(",")
                            binary=android.util.Base64.decode(payload,android.util.Base64.DEFAULT)
                        }
                    }
                    importGltfJson(root,binary,0,scene); "glTF importado (buffer embutido/base64; buffers externos requerem GLB)"

                }
                "fbx" -> "FBX reconhecido, mas o importador FBX ainda não está incluído. Converta para GLB/glTF."
                else -> "Formato não suportado: .$ext"
            }
        } catch(t:Throwable) { "Falha ao importar: ${t.message}" }
    }
    private fun importGltfJson(root:JSONObject,glb:ByteArray?,binStart:Int,scene:Scene) {
        val meshes=root.optJSONArray("meshes") ?: error("Nenhuma malha")
        val accessors=root.optJSONArray("accessors") ?: error("Accessors ausentes")
        val views=root.optJSONArray("bufferViews") ?: error("BufferViews ausentes")
        val buffers=root.optJSONArray("buffers")
        for(mi in 0 until meshes.length()) {
            val primitives=meshes.getJSONObject(mi).getJSONArray("primitives")
            for(pi in 0 until primitives.length()) {
                val p=primitives.getJSONObject(pi);val attrs=p.getJSONObject("attributes")
                val pos=attrs.optInt("POSITION",-1);if(pos<0)continue
                val acc=accessors.getJSONObject(pos);val view=views.getJSONObject(acc.getInt("bufferView"))
                val count=acc.getInt("count");val offset=view.optInt("byteOffset",0)+acc.optInt("byteOffset",0)
                val stride=view.optInt("byteStride",12)
                val data=glb ?: error("Buffer binário ausente. Use GLB ou glTF com buffer base64 embutido.")
                val bb=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);val vertices=mutableListOf<V3>()
                for(i in 0 until count){val o=binStart+offset+i*stride
                    vertices.add(V3(bb.getFloat(o),bb.getFloat(o+4),bb.getFloat(o+8)))}
                val faces=mutableListOf<Face>();val idx=p.optInt("indices",-1)
                if(idx>=0) {
                    val ia=accessors.getJSONObject(idx);val iv=views.getJSONObject(ia.getInt("bufferView"))
                    val io=binStart+iv.optInt("byteOffset",0)+ia.optInt("byteOffset",0)
                    val ib=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);val n=ia.getInt("count")
                    val indices=(0 until n).map { k->when(ia.getInt("componentType")){5123->ib.getShort(io+k*2).toInt() and 65535;5125->ib.getInt(io+k*4);else->ib.get(io+k).toInt() and 255} }
                    for(i in indices.indices step 3)if(i+2<indices.size)faces.add(Face(indices[i],indices[i+1],indices[i+2]))
                } else for(i in vertices.indices step 3)if(i+2<vertices.size)faces.add(Face(i,i+1,i+2))
                scene.add(Mesh("Imported_${mi}_${pi}",vertices,faces.map{intArrayOf(it.a,it.b,it.c)}.toMutableList()))
            }
        }
    }
}
