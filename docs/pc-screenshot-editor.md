# Editor de captura de tela e "Copiar texto"

Recurso da ROM LineageOS for PCs, no SystemUI (`packages/SystemUI/src/com/android/systemui/screenshot`).

Para desenhar antes de tirar o print, na própria tela de captura, veja `docs/pc-capture-draw.md`.

## Editor

Logo depois da captura, o botão **Editar** da prévia abre o editor do próprio SystemUI
(`screenshot/editor/ScreenshotEditorActivity`) quando nenhum outro editor está instalado:

- caneta com seis cores e duas espessuras (fino e grosso);
- marca-texto, translúcido e largo, com as mesmas cores e espessuras;
- caixa de texto: toque na imagem para escrever; toque no texto para mudar (texto vazio apaga),
  arraste para mover; a espessura escolhe o tamanho da letra;
- cortar, com as alças do `scroll/CropView` (o mesmo da captura longa);
- desfazer e refazer (Ctrl+Z, Ctrl+Y ou Ctrl+Shift+Z); Ctrl+S salva.

**Salvar grava a imagem editada por cima da própria captura** (a mesma entrada do MediaStore, no mesmo
formato), então a galeria continua com um arquivo só. **Compartilhar** salva do mesmo jeito e abre o
compartilhamento com esse arquivo. **Cancelar** fecha sem mexer na captura.

Ordem de escolha do editor em `ActionIntentCreator.createEdit`: `config_preferredScreenshotEditor`, depois
`config_screenshotEditor` (se instalado), depois o editor embutido. A edição da captura longa passa pelo
mesmo caminho.

No modo PC (tela grande, `config_enableLargeScreenScreencapture` do produto `desktop`) o AOSP escondia o
botão Editar porque a miniatura fazia esse papel; aqui a miniatura abre o visualizador, então o botão
Editar aparece nos dois modos. Tocar na miniatura continua abrindo o visualizador.

Marcas ficam em pixels da captura (`editor/Marks.kt`), então redimensionar a janela não as move e o
arquivo salvo sai em tamanho cheio. Capturas acima de 64 MB em memória são reduzidas pela metade ao abrir.

## Copiar texto

Botão **Copiar texto** na prévia: abre a captura no Visualizador (PcViewer) já em "Selecionar texto"
(OCR offline do PcViewer, `org.lineageos.pcviewer.action.SELECT_TEXT`). O componente vem de
`config_screenshotTextSelector` (padrão `org.lineageos.pcviewer/org.lineageos.pcviewer.MainActivity`).
O botão só aparece quando esse componente está instalado. O download dos arquivos de idioma continua
opcional e perguntado pelo Visualizador.

## Testar

1. Print Screen; na prévia, Editar: desenhar com caneta e marca-texto, trocar cor e espessura, pôr um
   texto, cortar, desfazer e refazer; Salvar; abrir a captura no Visualizador e conferir.
2. Repetir com Compartilhar e com Cancelar (a captura não muda).
3. Copiar texto: abre o Visualizador com a seleção de texto.
4. Captura longa: Editar abre o mesmo editor.
