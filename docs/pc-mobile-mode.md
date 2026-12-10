# Modo celular (por app)

Recurso da ROM LineageOS for PCs. Para os apps marcados, e só para eles, o aparelho parece um celular
travado, com o perfil de dispositivo escolhido. O sistema e os apps não marcados continuam vendo o PC.
Comparável ao PropImitationHooks/PixelProps de outras ROMs; código nosso, escrito nesta árvore.

Estado: núcleo no `frameworks/base` (branch `mobile-mode`). **Não foi compilado nem testado** (build de
ISOs em andamento). Precisa de build e medição na VM, ver "Como medir".

## O que faz

Para um pacote marcado, ao ligar o processo (`ActivityThread.handleBindApplication`, antes de qualquer
código do app):

1. **Perfil de aparelho**: `Build.MODEL/BRAND/MANUFACTURER/DEVICE/PRODUCT/FINGERPRINT/ID/DISPLAY/HARDWARE/
   BOOTLOADER` e `Build.VERSION.SECURITY_PATCH` ganham os valores do perfil, e as propriedades
   `ro.product.*` (também por partição), `ro.build.fingerprint` etc. lidas por `SystemProperties` também.
2. **Recursos**: `hasSystemFeature` e `getSystemAvailableFeatures` (em `ApplicationPackageManager`, no
   processo do app) escondem `android.hardware.type.pc`, `android.software.freeform_window_management` e
   `com.google.desktop.gms`, mais o `Features.Hide` do perfil, e anunciam o `Features.Add` do perfil.
3. **Verified boot seguro**, só para o app: `ro.boot.verifiedbootstate=green`, `ro.boot.flash.locked=1`,
   `ro.boot.vbmeta.device_state=locked`, `ro.boot.veritymode=enforcing`.
4. **Sem test-keys**: `Build.TAGS=release-keys`, `Build.TYPE=user` (e `IS_USER/IS_USERDEBUG/IS_ENG`).
   `ro.build.fingerprint`, `ro.build.display.id` e `ro.build.description` reais perdem `test-keys` e
   `userdebug` quando o perfil não traz valor próprio.
5. **SELinux**: `SELinux.isSELinuxEnforced()` e `ro.boot.selinux` respondem "enforcing" ao app marcado.

Sem perfil escolhido (`pc_device_profile_id` vazio ou arquivo inexistente) valem só os itens 2 (parte fixa),
3, 4 e 5: o app continua com a marca/modelo do PC, mas com estado seguro.

## Como funciona (pontos no código)

| Arquivo | Papel |
|---|---|
| `core/java/android/provider/Settings.java` | Constantes `Settings.Secure.PC_DEVICE_PROFILE_*` |
| `services/.../am/CoreSettingsObserver.java` | Propaga as 4 chaves a todo processo de app e reenvia quando mudam (sem polling, sem binder por app) |
| `core/java/android/app/ActivityThread.java` | `handleBindApplication` chama `MobileMode.bind(pacote, coreSettings)` |
| `core/java/com/android/internal/pc/MobileMode.java` | Decide se o pacote é alvo; instala o plano; responde recursos |
| `.../pc/MobileModePlan.java` | Monta o mapa de propriedades e as listas de recursos (perfil + parte fixa) |
| `.../pc/BuildSpoofer.java` | Escreve os campos de `android.os.Build` por reflexão (tabela campo -> propriedade) |
| `.../pc/DeviceProfile*.java` | Lê `/product/etc/pc-device-profiles/<id>.properties`; id só `[A-Za-z0-9_-]` |
| `.../pc/MobileModeController.java` | **Ponto de API para a UI** (ver abaixo) |
| `core/java/android/os/SystemProperties.java` | Mapa de substituição por processo (`setOverrides`); sem mapa custa uma leitura volatile |
| `core/java/android/os/SELinux.java` + `core/jni/android_os_SELinux.cpp` | `isSELinuxEnforced` virou método Java; o nativo passou a `nativeIsSELinuxEnforced` |
| `core/java/android/app/ApplicationPackageManager.java` | Filtro de recursos no processo do app |
| `data/pc-device-profiles/` | Perfis de exemplo + `Android.bp` (`prebuilt_etc`, partição product) |

Por que o filtro de recursos fica no processo do app e não no `PackageManagerService`: o app responde
`hasSystemFeature` por memória compartilhada (`SystemFeaturesCache`) sem passar pelo system_server, então
filtrar no PMS não cobriria; e assim o `system_server`, o `WindowManagerService` (`FEATURE_PC`), o
SystemUI, o Launcher e os nossos apps não têm nenhum caminho de código novo.

Segurança: o plano só entra se `Process.myUid() >= FIRST_APPLICATION_UID`, então um pacote de uid de
sistema nunca é afetado, mesmo que o usuário o coloque na lista. Qualquer exceção em `MobileMode.bind`
é registrada e o app sobe normalmente com o PC real.

## Chaves `Settings.Secure` (por usuário)

| Chave | Tipo | Significado |
|---|---|---|
| `pc_device_profile_enabled` | 0/1 | Liga o modo. Padrão desligado |
| `pc_device_profile_id` | texto | Nome do arquivo de perfil sem `.properties` (ex.: `pixel_9a`). Vazio = só estado seguro |
| `pc_device_profile_packages` | lista por vírgula | Pacotes extras além de `com.android.vending`, `com.google.android.gms`, `com.google.android.gsf` |
| `pc_device_profile_generation` | inteiro | Sobe a cada troca (invalida caches; o `MobileModeController` incrementa) |

O app lê as chaves **ao iniciar**. Trocar de perfil ou desligar vale depois de um force-stop do app alvo;
o `MobileModeController` já faz isso para a lista inteira. Não precisa reiniciar o sistema.

## Perfis

Um arquivo por aparelho em `/product/etc/pc-device-profiles/`, chaves no padrão Aurora Store
(`Build.MODEL`, `Build.FINGERPRINT`, ..., `UserReadableName`, `Platforms`, `Screen.*`). Extensão nossa:
`Features.Add` e `Features.Hide` (lista por vírgula); na Aurora `Features` é a lista inteira, aqui é só o
que se acrescenta ou esconde. Aplicados hoje: as chaves `Build.*` e as duas de recursos. `Platforms`,
`Screen.*`, `TouchScreen` etc. ficam no arquivo para o catálogo, mas **não** são simulados nesta etapa
(tela e ABI continuam as do PC; ver relatório 4.3, passos 4 e 5).

Os 3 perfis entregues (`pixel_9a`, `galaxy_s25`, `pixel_tablet`) são **exemplos**: os valores são plausíveis
e não foram conferidos com aparelho real. O dono e o usuário ajustam. Perfil novo = arquivo novo; para ir
na imagem, um módulo `prebuilt_etc` no `Android.bp` da pasta.

**Falta no tree do device** (outro repo): adicionar `pc-device-profile-pixel_9a`, `-galaxy_s25` e
`-pixel_tablet` ao `PRODUCT_PACKAGES` de `device/pc/pc_x86_64/device.mk`, e atualizar o README do device.
Enquanto isso não for feito, os módulos existem mas nenhuma imagem os instala.

## Pontos prontos para a UI (outros repos)

API para o Settings (app de sistema com `WRITE_SECURE_SETTINGS` e `FORCE_STOP_PACKAGES`):
`com.android.internal.pc.MobileModeController` (`isEnabled`, `getProfileId`, `getExtraPackages`,
`listProfiles`, `setEnabled`, `setProfile`, `setExtraPackages`). `DeviceProfile.getName()` é o texto da
linha da lista.

UI proposta (não implementada nesta etapa):
- Configurações > Sistema > "Aparelho para a Play Store": interruptor "Fingir outro aparelho", lista
  de perfis (radio, com a opção "Este PC"), "Apps que recebem o perfil" (Play Store e Play Services fixos,
  botão para adicionar), texto curto em pt-BR/en, sem travessão.
- Ladrilho "Modo celular" nas Configurações rápidas (`SystemUI/.../qs/tiles/`), alterna o interruptor e
  mostra o perfil no subtítulo, usando o mesmo `MobileModeController`.

## O que passa e o que não

- **Play Integrity BASIC**: é a meta. Os sinais de build (test-keys, userdebug, boot state vazio, SELinux
  permissive) deixam de ser vistos pelo app marcado. Se passa de fato **não foi medido**: na VM de
  2026-12-10 o veredito era NO_INTEGRITY e o BASIC depende também da attestation de software do
  KeyMint e do que o servidor aceita. Precisa de medição.
- **DEVICE e STRONG: não são o alvo e não são alcançáveis aqui.** Exigem uma cadeia de certificados
  assinada pela raiz do Google, gerada por hardware (TEE/StrongBox) com bootloader travado atestado.
  Simular o hardware não adianta: quem assina a cadeia é a chave de fábrica do fabricante, que não temos;
  uma cadeia falsa é rejeitada pelo servidor. O único atalho conhecido é usar uma keybox vazada de
  terceiros, que viola os termos do Google e é revogada em lote. Não está no código e não deve entrar.
  Isso pode mudar só se existir um caminho de hardware real (TPM/Secure Boot com attestation aceita).
- Apps de banco e jogos com anticheat que exigem DEVICE/STRONG continuarão recusando.
- O que o app pode ler **por fora do Java** não é coberto: `getprop`/`__system_property_get` nativos (o
  DroidGuard do GMS lê assim), `/proc`, `/sys/fs/selinux/enforce`, `getenforce` por `exec`. Cobrir isso
  exigiria hook nativo ou namespace de montagem por app (maior e mais frágil). O que fingimos é o que passa
  por `android.os.Build`, `SystemProperties` e `SELinux` Java.
- O usuário 10 (HSUM) segue aparecendo como perfil secundário para detectores (relatório 10); fora do escopo.

## SELinux: limitação

O modo global continua **permissive** (decisão do dono) e não é tocado. Só a resposta Java
(`SELinux.isSELinuxEnforced()`) e a propriedade `ro.boot.selinux` mudam, e só no processo marcado.
Leitura direta de `/sys/fs/selinux/enforce` ou `getenforce` por `exec` ainda mostra Permissive. Quando o
sistema virar enforcing, o mascaramento deixa de ser necessário e a leitura real já coincide; o código
fica sem efeito e pode ser removido sem tocar no resto.

## Riscos

- `Build.*` por reflexão em campos `static final`: funciona se o ART não tiver inlinado o valor em código
  compilado AOT da boot image; se algum campo não mudar na VM, ver o log `PcMobileMode`.
- `SELinux.isSELinuxEnforced` deixou de ser `native`: toda chamada passa por um boolean volátil a mais, e a
  tabela JNI foi renomeada junto. Um erro de nome derruba o registro do JNI no boot: conferir no build.
- Trocar o perfil sem limpar dados da Play muda o que a Play vê no próximo início, mas o catálogo do
  servidor depende do checkin do GMS e do cache da Play (relatório 4.4). A troca "completa" (limpar GMS/GSF,
  novo GSF ID, perde a certificação de 25 h) **não** foi implementada aqui; é decisão de UI.
- Pacote extra marcado pelo usuário vê um celular: apps do próprio PC (modo desktop) marcados perdem
  `FEATURE_PC` no processo deles. É escolha do usuário, mas fica o aviso na tela.

## Como medir (depois do build)

Na VM, com `adb install` dos detectores do relatório 10: ligar `settings put secure pc_device_profile_enabled 1`
(e `pc_device_profile_id pixel_9a`), `am force-stop` no app e conferir: Ruru e SPIC (BASIC), `Build.MODEL`
dentro do GMS, `dumpsys package features` do ponto de vista do Phonesky, e que o Settings, o Launcher e os
nossos apps seguem com `FEATURE_PC`. Sem o modo ligado, o diff de comportamento deve ser nulo.
