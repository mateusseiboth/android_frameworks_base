# Desenhar na tela de captura

Recurso da ROM LineageOS for PCs, no SystemUI
(`packages/SystemUI/src/com/android/systemui/screencapture/record/largescreen/draw`). É o
comportamento da extensão do GNOME Screenshot Draw (do próprio dono do projeto), escrito para a tela
de captura de tela grande do Android (`config_enableLargeScreenScreencapture`, ligada no produto
`desktop`).

Ao abrir a tela de captura (Print Screen, ou o atalho de área) aparece, abaixo da barra da captura,
uma segunda barra com:

- **Ferramentas**: seleção de área (o comportamento original), caneta, marca-texto, linha, seta,
  retângulo, elipse e triângulo.
- **Preencher formas**: retângulo, elipse e triângulo saem sólidos (bom para tampar dado sensível).
- **Cores**: vermelho, laranja, amarelo, verde, azul, roxo, branco e preto.
- **Espessuras**: fina, média e grossa.
- **Desfazer** e **Limpar desenho** (limpar também se desfaz).
- **Capturar tela**: tira o print do modo atual com o desenho, como o botão original da captura.

A barra se move pela alça na ponta esquerda. Ela fica onde foi deixada nas próximas aberturas e volta
ao lugar de origem quando os monitores mudam (um a mais ou a menos, ou outra resolução). A posição
fica só na memória do SystemUI.

O desenho vale nos modos **Seleção** e **Tela**. No modo **Janela** e na gravação de tela a barra
e o desenho somem e a captura segue o caminho original. Fechar a tela de captura apaga o desenho.

Com uma ferramenta de desenho escolhida, o ponteiro desenha e não mexe na área selecionada nem no
botão de captura original, que fica sob o desenho. Para capturar, use o botão **Capturar tela** da
barra, ou `Enter` (também `Ctrl+Enter`). Para ajustar a área, volte para **Seleção de área** (`X`).
Formas fora da área selecionada aparecem esmaecidas, porque ficam fora do print.

## Atalhos

| Tecla | Ação |
| --- | --- |
| `X` | Seleção de área |
| `D` | Caneta |
| `H` | Marca-texto |
| `L` | Linha |
| `A` | Seta |
| `R` | Retângulo |
| `E` | Elipse |
| `T` | Triângulo |
| `F` | Liga e desliga o preenchimento |
| `Ctrl+Z` | Desfazer |
| `Enter`, `Ctrl+Enter` | Captura, com uma ferramenta de desenho escolhida |

## Onde o desenho entra no print

- `PreCaptureUI` ganha duas camadas: `CaptureDrawOverlay` (desenho e captador do ponteiro, acima da
  seleção de área e abaixo das barras) e `CaptureDrawToolbarHost` (a barra).
- O botão Capturar tela da barra e o `Enter` chamam `PreCaptureViewModel.beginCapture`, o mesmo do
  botão original: `beginPartialScreenshot` na Seleção, `beginFullscreenScreenshot` na Tela.
- `LargeScreenCaptureContent` envolve a tela num `DrawShortcutsBox`, que recebe os atalhos antes da
  parte focada (`onPreviewKeyEvent`).
- `PreCaptureViewModel.beginPartialScreenshot` e `beginFullscreenScreenshot` tiram uma cópia do
  desenho (`CaptureDrawViewModel.snapshot`) antes de esconder a tela e a passam ao
  `ScreenshotInteractor`.
- `ScreenshotInteractor.requestPartialScreenshot` captura a área como antes e grava o desenho nela
  (`CaptureDrawingComposer.burnInto`, recortado e deslocado para a área).
- `ScreenshotInteractor.requestFullscreenScreenshot` sem desenho segue igual. Com desenho, captura a
  tela inteira no próprio SystemUI (`ImageCapture.captureDisplay`), grava o desenho e envia como
  imagem pronta (`TAKE_SCREENSHOT_PROVIDED_IMAGE`).

Daí em diante é o fluxo normal da captura: o arquivo em Imagens/Capturas de tela (ou a pasta
escolhida), a cópia para a área de transferência (que copia o arquivo salvo), a prévia e o editor de
depois da captura (`docs/pc-screenshot-editor.md`). Se gravar o desenho falhar, o print sai sem ele.

O mesmo código (`CaptureDrawRenderer`) pinta a tela e a imagem salva, então o que se vê é o que se
grava. As coordenadas são pixels da tela: a janela da captura cobre a tela toda.

## Testar

1. Print Screen, modo Seleção: desenhar com cada ferramenta, trocar cor, espessura e preenchimento;
   desfazer; limpar e desfazer o limpar. Voltar para Seleção de área, ajustar a área e capturar.
   Conferir o arquivo salvo e colar a cópia num app: o desenho está lá, recortado na área.
2. Modo Tela: desenhar e capturar com o botão Capturar tela da barra, sem voltar para `X`; repetir
   com `Enter`. O print inteiro tem o desenho. No modo Seleção, o mesmo botão captura a área.
3. Modo Janela e Gravar: a barra some; o print da janela sai sem desenho.
4. Arrastar a barra, fechar e abrir de novo: ela está no mesmo lugar. Ligar ou desligar um monitor:
   ela volta ao topo.
5. Fechar a tela de captura com desenho: ao abrir de novo, está limpa.
