#include <jni.h>
#include <vector>
#include <cstdint>
#include <exception>
#include "manifold/manifold.h"
#include "manifold/mesh.h"

using manifold::Manifold;
using manifold::MeshGL;
using manifold::OpType;

static bool readMesh(JNIEnv* env, jfloatArray vertices, jintArray indices, MeshGL& out) {
    if (!vertices || !indices) return false;
    const jsize nv = env->GetArrayLength(vertices);
    const jsize ni = env->GetArrayLength(indices);
    if (nv < 9 || ni < 3 || nv % 3 != 0 || ni % 3 != 0) return false;

    std::vector<jfloat> v(nv);
    std::vector<jint> ix(ni);
    env->GetFloatArrayRegion(vertices, 0, nv, v.data());
    env->GetIntArrayRegion(indices, 0, ni, ix.data());
    if (env->ExceptionCheck()) return false;

    out.numProp = 3;
    out.vertProperties.assign(v.begin(), v.end());
    out.triVerts.reserve(ni);
    for (jint i : ix) {
        if (i < 0 || static_cast<jsize>(i) >= nv / 3) return false;
        out.triVerts.push_back(static_cast<uint32_t>(i));
    }
    // Merge coincident boundary vertices where possible. Manifold still validates
    // watertightness and orientation; this is not a repair of arbitrary open meshes.
    out = out.Merge(1e-6f);
    return true;
}

extern "C"
JNIEXPORT jfloatArray JNICALL
Java_com_nandox_polyforge_NativeBoolean_booleanMesh(
        JNIEnv* env, jobject,
        jfloatArray aVertices, jintArray aIndices,
        jfloatArray bVertices, jintArray bIndices,
        jint operation) {
    try {
        MeshGL aGL, bGL;
        if (!readMesh(env, aVertices, aIndices, aGL) ||
            !readMesh(env, bVertices, bIndices, bGL)) return nullptr;

        Manifold a(aGL), b(bGL);
        if (a.Status() != Manifold::Error::NoError ||
            b.Status() != Manifold::Error::NoError) return nullptr;

        Manifold result;
        if (operation == 0) result = a + b;
        else if (operation == 1) result = a - b;
        else if (operation == 2) result = a ^ b;
        else return nullptr;

        if (result.Status() != Manifold::Error::NoError) return nullptr;
        MeshGL mesh = result.GetMeshGL();
        const size_t triCount = mesh.triVerts.size();
        if (triCount > 12000000) return nullptr;

        std::vector<jfloat> flat;
        flat.reserve(triCount * 3);
        for (uint32_t index : mesh.triVerts) {
            const size_t p = static_cast<size_t>(index) * mesh.numProp;
            flat.push_back(mesh.vertProperties[p]);
            flat.push_back(mesh.vertProperties[p + 1]);
            flat.push_back(mesh.vertProperties[p + 2]);
        }
        jfloatArray output = env->NewFloatArray(static_cast<jsize>(flat.size()));
        if (!output) return nullptr;
        env->SetFloatArrayRegion(output, 0, static_cast<jsize>(flat.size()), flat.data());
        return output;
    } catch (const std::exception&) {
        return nullptr;
    } catch (...) {
        return nullptr;
    }
}
