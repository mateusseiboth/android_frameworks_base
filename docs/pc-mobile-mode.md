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

Sem perfil escolhido (`pc_device_profile_id` vazio ou arquivo inexistente, "Este PC") valem só os itens 3, 4 e 5:
o app continua com a marca/modelo do PC e **com os recursos de PC** (`type.pc`, freeform, `com.google.desktop.gms`),
com estado seguro. Só um perfil de celular esconde os recursos de PC; um perfil `Desktop=true` (Googlebook) os
mantém.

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
| `Zygote.java`, `com_android_internal_os_Zygote.cpp`, `ProcessList.java`, `CoreSettingsObserver.java` | Flag `MOBILE_MODE` e bind mount do `enforce` no namespace do app marcado (ver SELinux) |
| `core/java/android/app/ApplicationPackageManager.java` | Filtro de recursos no processo do app |
| `data/pc-device-profiles/` | Perfis (3) + `Android.bp` (`prebuilt_etc`, partição product) |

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
| `pc_device_profile_edits` | texto, `chave=valor` por linha | Edições do usuário no perfil escolhido (#511): `Base=<id>` e só os campos que diferem do perfil (`Build.MODEL=...`). Vazio = perfil como veio. Ver "Editar o aparelho" |
| `pc_device_profile_packages` | lista por vírgula | Pacotes extras além de `com.android.vending`, `com.google.android.gms`, `com.google.android.gsf` |
| `pc_device_profile_all_apps` | 0/1 | Modo "Todos os apps" (modo celular do sistema): todo app **que não é de sistema** recebe o aparelho, menos os de `pc_device_profile_excluded` (exige `enabled`=1). Nesse modo os 3 fixos (Play Store, Play Services/microG, GSF) **nunca** recebem, nem os apps de sistema (desktop, Launcher3, SystemUI, Settings, nossos apps Pc*), e `pc_device_profile_packages` não é usada. 0 = "Apps escolhidos" (os 3 fixos + a lista) |
| `pc_device_profile_excluded` | lista por vírgula | Só no "Todos os apps": pacotes que continuam vendo o PC, além dos de sistema e dos 3 fixos. Ao ligar o "Todos os apps", os launchers instalados pelo usuário entram nela |
| `pc_device_profile_generation` | inteiro | Sobe a cada troca (invalida caches; o `MobileModeController` incrementa) |
| `pc_device_profile_arm_abi_packages` | lista por vírgula | Pacotes que, além do aparelho, veem um processador ARM (#455). Só vale enquanto o pacote está marcado; os 3 fixos nunca recebem. Ver "Processador ARM" abaixo |
| `pc_device_profile_arm_abi_all` | 0/1 | Só no "Todos os apps" (#636): 1 = todo app marcado também vê o processador ARM, como se estivesse na lista acima. Padrão desligado. No "Apps escolhidos" não é usada |
| `pc_device_profile_gpu_packages` | lista por vírgula | Pacotes que, além do aparelho, veem uma GPU de celular (#636). Só vale enquanto o pacote está marcado; os 3 fixos nunca recebem. Ver "GPU de celular" abaixo |
| `pc_device_profile_gpu_all` | 0/1 | Só no "Todos os apps" (#636): 1 = todo app marcado também vê a GPU de celular. Padrão desligado |

O app lê as chaves **ao iniciar**. Trocar de perfil ou desligar vale depois de um force-stop do app alvo;
o `MobileModeController` já faz isso para a lista inteira. Não precisa reiniciar o sistema.

No "Todos os apps" o `MobileModeController` **não** fecha os apps abertos ao ligar, desligar ou trocar de perfil
(seria fechar todos): cada app muda na próxima vez que o processo dele subir. Fecha só o que muda de lado: ao trocar
de modo, os 3 fixos e a lista de escolhidos; ao mexer nas exclusões, só os pacotes que entraram ou saíram da lista.
A decisão por pacote é uma função pura (`MobileMode.isMarked`) das chaves do pacote de core settings, chamada no
`ProcessList` (lado nativo) e no `ActivityThread` (lado Java): custa um `split` da lista por início de processo, sem
binder.

## Perfis

Um arquivo por aparelho em `/product/etc/pc-device-profiles/`, chaves no padrão Aurora Store
(`Build.MODEL`, `Build.FINGERPRINT`, ..., `UserReadableName`, `Platforms`, `Screen.*`). Extensão nossa:
`Features.Add` e `Features.Hide` (lista por vírgula); na Aurora `Features` é a lista inteira, aqui é só o
que se acrescenta ou esconde. Aplicados hoje: as chaves `Build.*` e as duas de recursos. `Platforms`,
`Screen.*`, `TouchScreen` etc. ficam no arquivo para o catálogo, mas **não** são simulados nesta etapa
(tela e ABI continuam as do PC; ver relatório 4.3, passos 4 e 5).
Perfis entregues, com a fonte e o que não foi confirmado em comentário dentro de cada `.properties`:

| Perfil | Fonte | Situação |
|---|---|---|
| `pixel_9a` | Device tree do LineageOS `android_device_google_tegu`, branch `lineage-23.2`, `lineage_tegu.mk` (commit de 2026-02-04, `BP4A.260205.001`) | Fingerprint, descrição, id, modelo, marca e tela confirmados no tree. Patch 2026-02-05 derivado do id. Hardware, bootloader e densidade **não confirmados** (omitidos) |
| `pixel_tablet` | Idem, `android_device_google_tangorpro`, `lineage_tangorpro.mk` | Mesma situação |
| `galaxy_s25` | Sem tree do LineageOS. Web: modelo SM-S931B e build `S931BXXS8BZC1` (doc.samsungmobile.com, sammobile) | **Parcial**: fingerprint, id e patch **não confirmados** e deixados de fora (linha comentada com o formato). Device `pa1q` e product `pa1qxxx` não confirmados. Falta um `getprop ro.build.fingerprint` de um S25 real |

Perfis vindos da **Aurora Store** (19, um por aparelho): `hw_mate20`, `mi_a1`, `nk_drx`, `nothing_p1`,
`op_8_pro`, `oppo_r17`, `poco_f1`, `px_9_fold`, `rm_5_pro`, `rm_5i`, `rm_7`, `rm_note_12_4g`, `sm_a13_5g`,
`sm_f34_5g`, `sm_j5_prime`, `sm_s20_plus`, `sm_s25u`, `xm_11a`, `xp_5_dual`. Fonte: a biblioteca `gplayapi` da
Aurora (https://gitlab.com/AuroraOSS/gplayapi, `lib/src/main/resources/com/aurora/gplayapi/device/`, commit
`d6e46f04c550`, de 2026-12-03; GPL-3.0-or-later). Só os identificadores do aparelho (marca, modelo, device,
product, fingerprint, id, hardware, bootloader e os dados de catálogo) foram reescritos no nosso formato, com o
crédito em comentário; não copiamos os arquivos, os `Features` próprios dela nem o código. Pontos de atenção:
- Os fingerprints são os que a Aurora envia, de Android 8 a 15; são mais velhos que esta ROM (a versão de
  `Build.VERSION` não é falsificada) e não foram conferidos por nós em aparelho real.
- `poco_f1`, `rm_5_pro` e `rm_7` usam, na própria Aurora, o fingerprint de **outro aparelho** (um Pixel) com o
  modelo de Xiaomi/Realme. Mantido como está, com aviso no arquivo.
- `hw_mate20` é Huawei sem GMS; pouca utilidade com a Play aqui.
- A Aurora também traz perfis de Googlebook, Chromebook (`google_kiwi_x86_64`) e TV (`bravia_vu2`), que não
  entram: o modo celular é para celular e tablet.
- A Aurora confirmou `Build.HARDWARE` do `pixel_9a` (tegu) e do `pixel_tablet` (tangorpro), já aplicados, e o
  S25 Ultra (`sm_s25u`, SM-S938B, pa3q). O S25 comum (SM-S931B) continua sem fingerprint confirmado.

**Googlebook** (3 perfis, `Desktop=true`): `googlebook_acer_14`, `googlebook_asus_14`, `googlebook_lenovo_15`.
Marca, modelo, fingerprint e id vêm dos perfis "Googlebook OS Official Profile" da Aurora
(`acer_googlebook_14_moonstone`, `asus_googlebook_14_lapis`, `lenovo_googlebook_15_ruby`, gplayapi, mesmo commit).
Só entram Googlebooks x86_64 (o `Platforms` da Aurora começa por `x86_64`). O HP Googlebook 14 (`quartz`) e o Dell XPS
Googlebook (`mica`) são ARM (`Platforms=arm64-v8a,...`) e saíram (#450): com a identidade deles a Play entregou a
build arm64 do Google Play services (26.49.34, variante `100400`, contra `100800` nos PCs sem esse perfil), o
PackageManager aceita porque a `abilist` traz `arm64-v8a` (native bridge) e o GMS inteiro passa a rodar traduzido.
Ele carrega os módulos Chimera x86_64 (`dl-TfliteDynamiteDynamite...100800`), o `libtflite_gmscore_jni.so` x86_64
sobe no host (berberis: "library was loaded for the host platform"), o `libsemanticlocation_inference_jni.so` arm64
chama esse código como guest e o ndk_translation mata o processo em `berberis_HandleNoExec` a cada ~2,5 s. Perfil de
desktop novo só com `Platforms` x86_64. Quem tinha um dos dois escolhido volta para "Este PC" (o arquivo some, o
`find` devolve null e o Settings mostra "Este PC"). A imagem original do Googlebook (`/mnt/dados/gbos`,
`system_a.img`, build `CL3B.260622.271.R1` / 16452207, Android 17, patch 2026-09-01, `release-keys`) confirma o build
do fingerprint de Acer, ASUS e Lenovo e traz a lista de recursos (`system/etc/permissions/features.xml`). Entram em `Features.Add` os de desktop:
`com.google.desktop.gms` (o que faz a Play oferecer o Chrome de desktop), `com.google.desktop.AICORE_CROS_GPU`,
`com.google.android.desktop.recorder`, `com.google.android.gaming.game_controls` e
`com.google.android.feature.contextual_cursor`. Ficaram de fora os `PIXEL_*_EXPERIENCE`, `CONTEXTUAL_SEARCH` e
`GEMINI` (a Play passaria a oferecer apps só de Pixel) e os recursos de hardware da lista da Aurora (strongbox,
`device_unique_attestation`, GPS), que este PC não tem. `Desktop=true` é chave nossa. Não conferido em um
Googlebook real.

Perfil novo = arquivo novo; para ir na imagem, um módulo `prebuilt_etc` no `Android.bp` da pasta.

**Falta no tree do device** (outro repo): adicionar `pc-device-profile-pixel_9a`, `-galaxy_s25`,
`-pixel_tablet`, os 19 `pc-device-profile-<id>` da Aurora e `pc-mobile-mode-selinux-enforce` ao `PRODUCT_PACKAGES` de `device/pc/pc_x86_64/device.mk`, e atualizar o README do device.
Enquanto isso não for feito, os módulos existem mas nenhuma imagem os instala.

## Pontos prontos para a UI (outros repos)

API para o Settings (app de sistema com `WRITE_SECURE_SETTINGS` e `FORCE_STOP_PACKAGES`):
`com.android.internal.pc.MobileModeController` (`isEnabled`, `getProfileId`, `getExtraPackages`,
`listProfiles`, `setEnabled`, `setProfile`, `setExtraPackages`, `isAllApps`, `setAllApps`, `getExcludedPackages`,
`setExcludedPackages`, `getReadyProfile`, `getEdits`, `setEdit`, `resetEdits`). `DeviceProfile.getName()` é o texto da
linha da lista.

UI implementada (precisa de build para testar):
- **Settings** (`packages/apps/Settings`, worktree `~/android/wt/mobilemode-settings`, branch `mobile-mode`, a
  partir do `pc`): Configurações > Sistema > "Aparelho para a Play Store" (`MobileModeFragment.kt`,
  `MobileModePreferenceController.kt`, `res/xml/pc_mobile_mode_settings.xml`). Interruptor do modo, lista de
  aparelhos em diálogo de radio ("Este PC" no topo = id vazio, só estado seguro), "Apps que recebem o
  aparelho" (os 3 fixos mais os extras, com adicionar e remover). Tudo por `MobileModeController`, que já faz
  o force-stop dos apps marcados. Só aparece se algum dos 3 pacotes fixos está instalado.
  Escolha "Apps" com "Apps escolhidos" / "Todos os apps": no segundo a lista vira "Apps que continuam vendo este
  PC", com as linhas fixas (apps do sistema, Play Store, Play Services, GSF) e as exclusões do usuário (adicionar e
  remover; o seletor mostra só apps que não são de sistema).
- **Ladrilho** "Modo celular" (`SystemUI/.../qs/tiles/PcMobileModeTile.kt`, spec `pc_mobile_mode`): toque
  liga e desliga, subtítulo mostra o perfil, toque longo abre Sistema. Não entra sozinho nas Configurações
  rápidas: o usuário o adiciona pela edição.
- Para testar: ligar o interruptor, escolher o perfil, abrir a Play. Ou `settings put secure
  pc_device_profile_enabled 1` e `am force-stop` do app.

## Editar o aparelho (#511)

Em Configurações > Sistema > Aparelho para a Play Store, abaixo da lista de aparelhos, "Detalhes do aparelho" mostra
cada campo do perfil escolhido e deixa editar um por um, com "Restaurar" no fim. Com "Este PC" a seção some.

Campos: só os `Build.*` que o perfil já define, entre `BRAND`, `MANUFACTURER`, `MODEL`, `DEVICE`, `PRODUCT`,
`FINGERPRINT`, `ID`, `HARDWARE`, `BOOTLOADER` e `SECURITY_PATCH` (um perfil sem `Build.BOOTLOADER` não ganha esse
campo). `Features.*`, `Desktop` e as chaves de catálogo não são editáveis.

Validação (`DeviceProfileEdit.check`, a mesma no Settings, no `MobileModeController`, no app e no system_server):

| Campo | Aceita |
|---|---|
| todos | não vazio (espaços nas pontas são cortados), no máximo 91 caracteres (valor de propriedade curto: com 92 ou mais o `__system_property_get` nativo devolve texto de erro) |
| `BRAND`, `DEVICE`, `PRODUCT`, `ID`, `HARDWARE`, `BOOTLOADER` | só `[A-Za-z0-9._-]` (sem espaço; CDD 3.2.2) |
| `MANUFACTURER`, `MODEL` | ASCII imprimível (espaço sim, acento e quebra de linha não) |
| `FINGERPRINT` | `marca/produto/device:versão/id/incremental:(user\|userdebug\|eng)/tags`, partes em `[A-Za-z0-9._-]` (o `sanitize` continua trocando para `user/release-keys`) |
| `SECURITY_PATCH` | data real `AAAA-MM-DD` (2026-02-30 é recusada) |

Os 25 perfis entregues passam em todas as regras (conferido campo a campo). O fingerprint não precisa bater com
marca/produto/device: os perfis `poco_f1`, `rm_5_pro` e `rm_7` já vêm assim da Aurora.

Como o valor chega ao app:
- `MobileModeController.setEdit(campo, valor)` confere o valor; com erro não grava nada, devolve o código e os
  valores anteriores continuam. Valor igual ao do perfil apaga a edição daquele campo; sem nenhuma diferença a chave
  fica vazia.
- `DeviceProfileEdit.apply(perfil, edições)` é chamado em `MobileMode.bind` (lado Java) e em
  `MobileModeProps` (arquivo do lado nativo), então os dois lados veem o mesmo. Ele confere de novo cada linha: uma
  linha inválida (gravada por fora, por `settings put`, ou recusada por uma regra mais nova) é ignorada e o campo
  fica com o valor do perfil; edições de outro perfil (`Base` diferente) são ignoradas inteiras. Sem edições ele
  devolve o mesmo objeto do perfil: quem nunca editou recebe o perfil byte a byte igual.
- Trocar de aparelho na lista apaga as edições. "Restaurar" (`resetEdits`) apaga a chave e volta ao perfil exato; fica
  sempre habilitado enquanto há um aparelho escolhido, com o modo ligado ou não.
- Cada gravação sobe `pc_device_profile_generation` e fecha os apps marcados, como a troca de perfil.
- `MobileModeProps` regrava `/data/system/pc-mobile-mode/<usuário>.props` quando o id **ou** as edições mudam.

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

## SELinux: dois caminhos, Java e nativo

O modo global continua **permissive** (decisão do dono) e não é tocado. Só o processo marcado vê "enforcing".

**Java** (`ActivityThread.handleBindApplication`): `SELinux.isSELinuxEnforced()` e `ro.boot.selinux`
(via `SystemProperties`).

**Nativo** (novo): `ProcessList` põe `Zygote.MOBILE_MODE` (`1 << 29`) nas flags do processo quando o
pacote está marcado (lê o cache do `CoreSettingsObserver`, sem chamar o settings provider). Em
`SpecializeCommon` (`com_android_internal_os_Zygote.cpp`), ainda como root, depois de o app ter o próprio
mount namespace e antes do `setresuid`, o zygote faz bind mount de `/product/etc/pc-mobile-mode/selinux_enforce`
(conteúdo `1`) sobre `/sys/fs/selinux/enforce`. O flag é consumido ali e não chega ao ART. Mesmo padrão do
`ALLOW_TEXT_RELOCATIONS` do "Install old apps".

O que cobre: qualquer leitura por **arquivo** de `/sys/fs/selinux/enforce` dentro do app e dos filhos que ele
executa (herdam o namespace): `getenforce`, `libselinux` `security_getenforce()` nas bibliotecas nativas
do app, incluindo as do GMS/DroidGuard que usam essa via. O selinuxfs real e o modo real não mudam, nem para
o resto do sistema.

O que ainda escapa:
- `/sys/fs/selinux/status` (página mapeada que o `selinux_status_getenforce` lê): não substituída; seu
  formato é binário e a substituição é possível, mas não foi feita.
- `/proc/self/mountinfo` mostra o bind mount extra; um detector que procure por ele o acha.
- Quem lê a política (`/sys/fs/selinux/policy`) ou o log de negações (`logcat`, `dmesg`) ainda vê permissive.

Depende do módulo `pc-mobile-mode-selinux-enforce` estar na imagem (ver abaixo). Sem o arquivo o zygote
registra um aviso e pula o mascaramento; o app sobe normalmente.

Quando o sistema virar enforcing, o mascaramento deixa de ser necessário e a leitura real já coincide; o
código fica sem efeito e pode ser removido sem tocar no resto.

## Propriedades nativas: overlay por app (`resetprop` por processo)

Para quem lê propriedades por código nativo (`__system_property_get` do bionic, `getprop` por `exec`,
DroidGuard do GMS), o app marcado ganha a **própria visão** de `/dev/__properties__`, sem mexer na global. É o
equivalente a um `resetprop`, só que dentro do mount namespace do processo e dos filhos dele. Escolhi overlay
e não `resetprop` porque `resetprop` mudaria o valor para o sistema inteiro (e `ro.*` não troca em tempo de
execução), contra a regra "só os apps marcados".

Como funciona:
1. `ProcessList` (system_server), ao iniciar um app marcado, chama `MobileModeProps.ensureWritten`, que grava
   `/data/system/pc-mobile-mode/<usuário>.props` (`nome=valor` por linha) com o resultado de
   `MobileModePlan` para o perfil escolhido (só reescreve se o perfil mudou). Mesma fonte do Java. Desde o #653
   grava também `<usuário>.arm.props`, o plano com o processador ARM, que o zygote usa para os processos com
   `MOBILE_MODE_ARM_CPU`; `nome=` (valor vazio) remove a propriedade da cópia.
2. No filho do zygote (`SpecializeCommon`, ainda root, já no namespace do app, junto do mascaramento do
   `enforce`), `ApplyPcPropOverlay` (`com_android_internal_os_PcPropOverlay.cpp`) lê esse arquivo, descobre com
   o `property_info` em qual arquivo de área cada propriedade mora (`libpropertyinfoparser`) e monta um tmpfs
   privado: os arquivos de área **sem** override são bind mounts dos reais (continuam vivos), e os que têm
   override são cópias editadas (altera ou acrescenta a propriedade no trie, no mesmo formato do bionic).
3. O tmpfs é montado sobre `/dev/__properties__` e `__system_properties_init()` faz o libc largar o mapeamento
   antigo das áreas editadas e abrir as cópias. Tudo que pode falhar acontece antes de cobrir o diretório; se
   falhar, nada muda e o app segue só com o Java.

Cobertura: todas as propriedades do plano, inclusive as pedidas: `ro.build.fingerprint`,
`ro.system.build.fingerprint`, `ro.vendor.build.fingerprint`, `ro.product.build.fingerprint`,
`ro.bootimage.build.fingerprint` (e `ro.odm.`/`ro.system_ext.`), `ro.build.version.security_patch` e
`ro.vendor.build.security_patch` (quando o perfil traz `Build.SECURITY_PATCH`), `ro.product.*` por partição,
`ro.build.tags/type`, `ro.boot.verifiedbootstate`, `flash.locked`, `vbmeta.device_state`, `veritymode`,
`ro.boot.selinux`. As ausentes (as de boot, hoje vazias) são acrescentadas. Vale para o app e para os filhos
que ele executa (`getprop`).

O que ainda escapa e riscos:
- Outras propriedades do **mesmo arquivo de área** de uma editada viram foto do momento em que o app subiu
  (as demais áreas seguem vivas). Os `ro.*` não mudam, mas uma propriedade dinâmica que caia no mesmo arquivo
  ficaria parada naquele processo.
- Quem lê a propriedade por outro caminho que não o bionic (por exemplo, `/proc/cmdline` para `ro.boot.*`, ou
  `/dev/__properties__` aberto direto e interpretado à mão) vê o formato real do arquivo, que agora é o editado.
- O mapa de substituição do Java continua (cobre o que o zygote já tinha mapeado antes do overlay).
- Com SELinux enforcing, o zygote precisa de permissão para criar `/dev/.pc_props`, montar tmpfs, ler
  `/data/system/pc-mobile-mode` e rotular os arquivos; a política ainda não tem essas regras (hoje permissive).
- Não compilado: o formato de área foi copiado do bionic desta árvore (`prop_area.h`, `prop_info.h`,
  `prop_area.cpp`); um erro ali só afeta o app marcado, mas precisa de teste em VM (`getprop` dentro do app,
  por exemplo pelo SPIC e por um `adb shell run-as`-equivalente de app de teste).
- `Android.bp`: `libpropertyinfoparser` entrou nas `static_libs` do alvo android do `libandroid_runtime` e o
  `.cpp` novo na lista de fontes; conferir no build.

## Voltar para "Este PC": o que a Play guarda

Causa encontrada: com o modo ligado e nenhum perfil ("Este PC"), os recursos de PC (`type.pc`, freeform e
`com.google.desktop.gms`) ainda eram escondidos do app marcado. Então a Play continuava vendo um aparelho sem
`com.google.desktop.gms` e oferecendo o Chrome de celular, mesmo sem cache. Corrigido: sem perfil, ou com um perfil
`Desktop=true`, nada é escondido.

Sobre cache (não confirmado em aparelho): o Phonesky guarda a configuração do aparelho num armazém próprio
(`DEVICE_CONFIG_VALUESTORE`) e pede um novo token de configuração ao servidor (`RequestDeviceConfigToken`,
`force_device_config_token_update`) quando detecta que a configuração mudou; as strings estão no `Phonesky.apk` do
Googlebook, mas o arquivo exato e a regra de mudança só se confirmam rodando. O GMS manda o fingerprint no checkin, que
se repete sozinho. Hoje a troca de perfil só faz force-stop da Play e do GMS (o Phonesky relê os recursos ao subir).
Se mesmo assim a Play continuar com o catálogo antigo, o mínimo, sem apagar conta nem apps, é: Configurações > Apps >
Google Play Store > Armazenamento > Limpar cache (e, se não bastar, Limpar armazenamento da Play Store, que não mexe
na conta Google nem nos apps instalados), depois abrir a Play. Não automatizei isso: o Settings não tem a permissão
`DELETE_CACHE_FILES` e limpar os dados da Play desfaz as configurações dela.

## Processador ARM (por app, #455)

Para os pacotes de `pc_device_profile_arm_abi_packages` que estão marcados, o plano (`MobileModePlan.create(perfil,
true)`) ganha `ro.product.cpu.abi=arm64-v8a`, `ro.product.cpu.abilist=arm64-v8a,armeabi-v7a,armeabi`,
`abilist64=arm64-v8a`, `abilist32=armeabi-v7a,armeabi` e as mesmas listas em `ro.<partição>.product.cpu.abilist*`
(system, vendor, odm, product, system_ext) onde o build as define. O `BuildSpoofer` escreve com elas
`Build.SUPPORTED_ABIS`, `SUPPORTED_64_BIT_ABIS`, `SUPPORTED_32_BIT_ABIS`, `CPU_ABI` e `CPU_ABI2` (pela bitness do
processo, como o `Build` faz). Mesmo ponto (`ActivityThread.handleBindApplication` -> `MobileMode.bind`), mesmo
mecanismo (`SystemProperties.setOverrides` + JNI), só no processo do app.

Por que não quebra o carregamento de bibliotecas nativas:
- o ABI do app (`ApplicationInfo.primaryCpuAbi`/`secondaryCpuAbi`) é decidido na instalação pelo
  `PackageAbiHelperImpl.derivePackageAbi`, no system_server, com o `Build.SUPPORTED_ABIS` real dele;
- o `ProcessList` escolhe o zygote e o `instructionSet` pelo `primaryCpuAbi`, e o zygote liga a native bridge
  (`NeedsNativeBridge`, `com_android_internal_os_Zygote.cpp`) no fork, antes do `bindApplication`;
- o `LoadedApk` monta o caminho das bibliotecas pelo `ApplicationInfo` e pelo ISA da VM, e o código Java do app que
  lê `ro.dalvik.vm.isa.*` continua vendo o valor real (o plano não mexe nessas chaves);
- o lado nativo recebe as mesmas listas (#653) por um segundo arquivo do usuário, `<usuário>.arm.props`, que o zygote
  lê no lugar de `<usuário>.props` quando o processo tem `MOBILE_MODE_ARM_CPU`. Nada que carrega código nativo no
  processo do app lê essas propriedades depois do fork: o linker não lê nenhuma, o `libnativebridge` não lê
  propriedade (a native bridge foi carregada pelo zygote no boot, pelo `-XX:NativeBridge` do `AndroidRuntime`), e o
  `ro.dalvik.vm.isa.*` continua o real. Antes do #653 o arquivo nativo era montado sem as listas ARM, por cautela.

Quem recebe (#636): os pacotes da lista e, no "Todos os apps" com `pc_device_profile_arm_abi_all`=1, todo app
marcado (`MobileMode.isArmAbiTarget`). Antes do #636 o "Todos os apps" dava o aparelho a todo app, mas o processador
continuava só para a lista, então o DevCheck de um app fora dela mostrava o modelo do perfil com o processador x86.

**Nunca para app instalado com código x86** (#606): `MobileMode.isX86NativeApp(primaryCpuAbi)` tira do processador
ARM (Java, `<usuário>.arm.props` e `/proc/cpuinfo`) todo app cujo `ApplicationInfo.primaryCpuAbi` é `x86` ou
`x86_64`. O `ActivityThread` (`MobileMode.bind`) e o `ProcessList` (`isMobileModeArmTarget`) passam o mesmo
`primaryCpuAbi`, então os dois lados concordam. Motivo: biblioteca de app que procura `.so` pelo
`Build.SUPPORTED_ABIS[0]` quebra quando ele diz `arm64-v8a` e o app veio com o split `config.x86_64`. O SoLoader
(React Native, Discord, apps do Facebook) monta o `DirectApkSoSource` como `<apk>!/lib/arm64-v8a` e o app fecha na
abertura com `couldn't find DSO to load: libreactnative.so`; o ReLinker extrai pela mesma lista. App sem código nativo
(`primaryCpuAbi` nulo) e app ARM (rodando na native bridge) continuam recebendo o processador ARM. A tela de
Configurações (`MobileModeController.isArmAbiTarget`) mostra só a lista e o interruptor, sem essa exceção.

**SoC** (#636, `PhoneHardware`): junto das listas ARM o plano leva `ro.soc.manufacturer`, `ro.soc.model`,
`ro.board.platform` e `ro.product.board`, e o `BuildSpoofer` escreve `Build.SOC_MANUFACTURER`, `Build.SOC_MODEL` e
`Build.BOARD`. Valores do perfil pelas chaves `SoC.Manufacturer`, `SoC.Model`, `Board.Platform` e `Build.BOARD`; sem
elas (nenhum perfil entregue as tem ainda, e "Este PC") vale o padrão de um Snapdragon 8 Gen 2 (`QTI`, `SM8550`,
`kalama`, `kalama`), não conferido em aparelho real.

**`/proc/cpuinfo`** (#636): o `ProcessList` põe `Zygote.MOBILE_MODE_ARM_CPU` (`1 << 30`) junto de `MOBILE_MODE` quando
o app também vê o processador ARM (`MobileMode.isArmMarked`, mesma decisão do lado Java). No `SpecializeCommon` o
zygote faz bind mount da lista de CPUs ARM que os tradutores já entregam ao código ARM sobre `/proc/cpuinfo`, no
namespace do app: `/system/etc/berberis/cpuinfo.arm64.txt` no zygote64 e `/system/lib/arm/cpuinfo` no zygote32. O
`pc-arm-cpuinfo.sh` do device já reescreve esses arquivos com todas as CPUs do PC (#402), então a contagem bate com o
sysfs. Sem tradutor na imagem o arquivo não existe e o zygote só registra um aviso. O flag é consumido ali e não chega
ao ART.

**Telefone ARM sem rastros de emulador** (#653, mesma lista e mesmo interruptor do processador ARM, sem tela nova).
O plano ARM (`PhoneHardware.putPhoneTraits`), nos dois lados (Java e nativo):

| Propriedade | No PC | O app vê |
|---|---|---|
| `ro.dalvik.vm.native.bridge` | `libndk_translation.so` | `0`, como um celular |
| `ro.enable.native.bridge.exec`, `ro.berberis.version` | `1`, `16.0.0` | ausentes |
| `ro.kernel.qemu`, `ro.boot.qemu` | (ausentes no PC) | ausentes, mesmo numa VM |
| `ro.boot.hardware` | `pc` | o `Build.HARDWARE` do perfil |
| `ro.build.characteristics` | `desktop` | `default`, ou a chave `Build.CHARACTERISTICS` do perfil (perfil `Desktop=true` mantém) |
| `ro.board.platform` (SoC) | `pc` | o do perfil; o real passa para `ro.hardware.vulkan` (ver abaixo) |

Valor vazio no plano = propriedade ausente: no Java `SystemProperties.get` devolve `""` como para uma inexistente, e no
arquivo nativo `nome=` faz o `PcPropOverlay` tirar o nó do trie da cópia da área (`prop` = 0, que o `find` e o
`foreach` do bionic tratam como ausente). O carregador Vulkan do processo escolhe o driver por `ro.hardware.vulkan` e,
vazio (este PC), por `ro.board.platform`; com a plataforma do celular ele procuraria `vulkan.kalama.so`, então
`PhoneHardware.keepVulkanDriver` põe a plataforma real em `ro.hardware.vulkan`, que ele lê primeiro. O EGL não muda
(`ro.hardware.egl=mesa`, lido antes da plataforma).

**`uname`** (#653): com `MOBILE_MODE_ARM_CPU` o filho do zygote, ainda root e antes do seccomp, faz
`unshare(CLONE_NEWUTS)` e grava `aarch64` em `/proc/sys/kernel/arch`. O kernel do device (patch
`kernel/patches/0104-uts-kernel.arch-writable-in-a-UTS-namespace-of-its-own.patch`) deixa esse sysctl gravável só num
namespace UTS que não é o inicial, por quem tem `CAP_SYS_ADMIN` sobre ele; o resto do sistema segue `x86_64`. `uname -m`
e `uname()` no app e nos filhos dizem `aarch64`. ART e bionic só usam `sysname` e `release`; no x86_64 o `AT_PLATFORM`
é constante. Sem o patch a gravação falha, o namespace copiado fica igual ao real e o zygote só registra um aviso.

**Perfil coerente**: os padrões do `PhoneHardware` (Snapdragon 8 Gen 2, Adreno 740) valem para todo perfil sem as
chaves `SoC.*`/`GPU.*`, então um Pixel com a opção ARM vira "Pixel com Snapdragon". O `sm_s25u` (Galaxy S25 Ultra)
traz as próprias: `QTI`/`SM8750`, plataforma e board `sun`, `Adreno (TM) 830` com device ID `0x44050001` (o chip id
KGSL da tabela `freedreno_devices.py` do Mesa). Para um celular inteiro coerente: perfil Galaxy S25 Ultra + processador
ARM + GPU de celular. Plataforma e modelo do SoC não conferidos em aparelho real.

Limites: `getauxval(AT_HWCAP)` continua o do x86; as frequências em `/sys/devices/system/cpu` são as reais;
`System.getProperty("os.arch")` não é tocado: em app x86 fica `x86_64`/`i686`; em app ARM vale o que a native bridge
informar no `getAppEnv` (o ndk_translation de 32 bits traz `armv7l`).
App com bibliotecas x86 que escolhe sozinho qual `.so` extrair pelo `Build.SUPPORTED_ABIS` (SoLoader, ReLinker) pode
tentar a ARM num processo sem native bridge e falhar: nesse caso, tirar o app da lista.

## GPU de celular (por app, #636)

Para os pacotes marcados de `pc_device_profile_gpu_packages` (ou todo app marcado, no "Todos os apps" com
`pc_device_profile_gpu_all`=1), `MobileMode.bind` chama `PhoneHardware.applyGpu`, que põe no **ambiente do processo do
app** (`Os.setenv`, antes de qualquer código do app e antes do primeiro uso de GL/Vulkan; o zygote só pré-carrega o
driver, sem `eglInitialize` nem `vkCreateInstance`):

| Variável | Quem lê | O que muda |
|---|---|---|
| `force_gl_vendor`, `force_gl_renderer` | Mesa, opções driconf de todo driver gallium (o ambiente vence o drirc) | `GL_VENDOR`, `GL_RENDERER` |
| `MESA_GL_VERSION_INFO_OVERRIDE` | Mesa (nosso fork, `version.c`) | o texto depois do número em `GL_VERSION` (o número continua o real) |
| `MESA_VK_VENDOR_ID_OVERRIDE`, `_DEVICE_ID_`, `_DEVICE_NAME_`, `_DRIVER_VERSION_`, `_DRIVER_ID_`, `_DRIVER_NAME_`, `_DRIVER_INFO_` | Mesa (nosso fork, `vk_physical_device_override_identity` no `vkGetPhysicalDeviceProperties2` comum: RADV, ANV, hasvk, NVK, Venus) | `vendorID`, `deviceID`, `deviceName`, `driverVersion`, e `driverID`/`driverName`/`driverInfo` de `VkPhysicalDeviceDriverProperties` e `VkPhysicalDeviceVulkan12Properties` |
| `ANGLE_GL_VENDOR`, `ANGLE_GL_RENDERER` | ANGLE (já existentes no AOSP) | `GL_VENDOR`/`GL_RENDERER` de um app em ANGLE, no formato que o ANGLE usa num celular |

Por ser ambiente do processo, só aquele app e os filhos dele mudam; `debug.mesa.*` (global) não é usado. O Mesa lê o
ambiente antes das propriedades. O ANGLE e o renderizador de UI do Android (nomes de engine `ANGLE` e
`android framework`) continuam com os valores reais do Vulkan: escolhem contornos de driver pelo vendor ID. O EGL já
responde `EGL_VENDOR` "Android" em qualquer aparelho (libEGL do AOSP).

Valores: chaves do perfil `GPU.Vendor`, `GPU.Renderer`, `GPU.GlVersionInfo`, `GPU.VkVendorID`, `GPU.VkDeviceID`,
`GPU.VkDriverID`, `GPU.VkDriverName`, `GPU.VkDriverInfo`, `GPU.VkDriverVersion`; sem elas (nenhum perfil entregue as
tem ainda) vale um Adreno 740 (`Qualcomm`, `Adreno (TM) 740`, vendor `0x5143`, device `0x43050a01`, driver Qualcomm
512.676.0), não conferido em aparelho real.

Limites: a lista de extensões (`GL_EXTENSIONS` com `GL_MESA_*`, extensões Vulkan) e os limites da GPU continuam os
reais; o GL do próprio app (HWUI em SkiaGL) também vê o Adreno e pode aplicar os contornos de Adreno do Skia. Se um app
desenhar errado, tirá-lo da lista.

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
