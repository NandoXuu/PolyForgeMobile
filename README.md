# PolyForge Mobile — 0.3 (kernel CSG + edição de componentes)

Aplicativo Android nativo em Kotlin/OpenGL ES 2.0. O projeto é mobile-first e continua sem animação/rigging.

## Novidades desta versão

### Boolean / CSG
- Integração nativa C++ com **Manifold3D 3.4.1** via Android NDK + JNI.
- Operações Union, Difference e Intersect.
- O Boolean combina o objeto selecionado com o mesh anterior no Outliner. Para Difference, a operação é `objeto anterior - objeto selecionado`.
- A entrada é validada como malha fechada/manifold antes de chamar o kernel.
- O kernel exige sólidos fechados e orientados; planos e malhas abertas são recusados.
- O CMake baixa a versão fixada do Manifold na primeira compilação, então o primeiro build exige internet.

### Edit Mode e seleção
- Modos Object, Vertex, Edge e Face.
- Toque no viewport seleciona componentes do objeto ativo; Select All e Deselect também disponíveis.
- Mover, girar e escalar atuam nos componentes selecionados quando o app está em Edit Mode.
- Extrude usa a face selecionada quando há uma; sem seleção mantém o comportamento simples anterior.
- A seleção é exibida no viewport com marcadores/realces.

### Mirror Modifier
- Mirror X/Y/Z não depende da orientação da câmera.
- O mesh é recortado no plano do eixo, refletido e soldado no seam quando Mirror Merge está ativo.
- Seleção em vértices/arestas/faces da metade refletida é mapeada para o componente correspondente da metade editável.
- É um modificador de visualização/edição não destrutivo; o Boolean considera a geometria refletida.

### Loop Cut
- Não subdivide mais a malha inteira.
- Reconstitui quads a partir de pares de triângulos coplanares e percorre as arestas opostas a partir da aresta selecionada.
- Number of Cuts gera cortes apenas no loop percorrido.
- Testado no cubo primitivo: mantém a topologia fechada após o corte.
- Como a estrutura-base ainda armazena triângulos, loops em malhas triangulares arbitrárias ou superfícies não coplanares podem não ser reconstruídos.

### Câmera
- Frente, Trás, Direita, Esquerda, Topo, Base e Livre.
- Órbita e zoom por gesto continuam disponíveis.

### Performance
- Reuso de buffers de geometria entre frames; cache de geometria espelhada por mesh.
- CSG executado em C++ nativo, não no thread de renderização OpenGL.

## Outras funções mantidas
- Primitivas: cubo, plano, triângulo e esfera UV.
- Outliner e agrupamento básico.
- Transformações numéricas de objeto.
- Join sem soldar vértices.
- Subdivide triangular, Smooth aproximado, Inset, Extrude, Bridge Edge Loops, Merge by Distance e Merge at Center.
- Importação GLB básica e glTF com buffer base64 embutido.
- Imagem de referência como overlay semitransparente.

## Limitações conhecidas — importantes

- **Bevel Blender-style ainda não foi implementado.** O antigo bevel radial aproximado foi removido da interface. Foi adicionada uma estrutura Half-Edge com validação de bordas, twins, contornos e arestas não-manifold, mas um bevel real precisa construir faces de chanfro, tratar vértices de encontro, limites de largura, miter/overlap e segmentos. Não vou rotular uma deformação aproximada como bevel topológico.
- **FBX:** não foi incluído, conforme escopo. O parser ainda não existe; manter GLB/glTF evita prometer precisão inexistente.
- **glTF/GLB:** ainda não importa todos os materiais, UVs, texturas, skins, animações, nós e transformações.
- **Gizmos visuais:** a edição de componentes funciona por seleção e valores numéricos; gizmos de arrastar ainda não estão incluídos.
- **Loop Cut:** depende de conseguir reconstruir quads a partir de triângulos coplanares; não é um substituto universal de uma malha nativa de polígonos.
- **CSG:** malhas com buracos, auto-interseções, orientação inconsistente ou geometria degenerada podem ser recusadas pelo Manifold.
- **Boolean UI:** combina o objeto selecionado com o mesh anterior no Outliner; seleção múltipla ainda não existe.
- **Undo/redo, salvar projeto nativo e exportar GLB** ainda não estão implementados.
- Sem animação, rigging ou timeline.

## Compilar

1. Abra a pasta no Android Studio com JDK 17.
2. Instale Android SDK 35, Android NDK e CMake 3.22.1.
3. Execute `:app:assembleDebug`.
4. O primeiro build baixa Manifold3D pelo CMake FetchContent.
5. APK: `app/build/outputs/apk/debug/app-debug.apk`.

ABI configurada: `arm64-v8a` e `armeabi-v7a`. O código CSG é compilado pelo NDK e chamado pelo Kotlin através de JNI.

## Testes realizados nesta entrega

- Compilação Kotlin isolada de `Geometry.kt`, `MeshOps.kt` e `HalfEdgeTopology.kt`.
- Teste do loop cut no cubo: 1 e 2 cortes preservaram malha fechada/manifold.
- Teste do bisect + mirror + merge no cubo: a malha espelhada voltou a ser fechada/manifold.
- **Não foi possível executar o build Android completo neste ambiente:** não há Android SDK/NDK nem Gradle instalado aqui. A integração CMake/JNI ainda precisa ser confirmada no Android Studio ou GitHub Actions.
