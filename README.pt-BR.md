# Xtream

[English](README.md) | **Português** | [Español](README.es.md)

**Assista e grave a tela do seu Xbox 360 RGH direto no celular Android — sem placa de captura e sem PC.**

O Xtream é um aplicativo Android que recebe, pela rede local, a imagem e o
áudio capturados no console pelo módulo `Xbox360Stream.xex`
(360Stream/PERFORMER-AV). No celular você vê a tela do jogo em tempo real e
grava em MP4 (H.264 + AAC) com um toque.

Versão pública atual: **v1.1.3** — baixe o APK na
[página de releases](../../releases).

## O que há de novo na v1.1.3

- **Idioma automático** — English, Português ou Español, seguindo o
  idioma do celular, com seletor manual (🌐) no app.
- **IP do celular grande no topo** da tela — toque pra copiar. Esse
  IP é o valor do `PC_IP` no `PERFORMER-AV.ini`.
- **Presets de qualidade novos**, incluindo o **Batata 320×240** pra
  jogo pesado ou Wi-Fi fraco (lista completa abaixo).
- **Tela "O que há de novo"** mostrada uma vez depois de atualizar.
- **Aviso de atualização** — quando sair versão nova, o app mostra
  com botão de baixar. Verifica no máximo 1x/dia; toque em
  **Verificar atualização** pra verificar na hora.

Testado em um Xbox 360 RGH real: 640×480 a cerca de 24 FPS com áudio e
gravação MP4 funcionando, incluindo gravações seguidas.

## Requisitos

- Xbox 360 com **RGH**
- Celular Android e Xbox na **mesma rede local** (mesmo roteador;
  cabo de rede no Xbox ajuda na estabilidade)
- Pendrive com `Xbox360Stream.xex` e `PERFORMER-AV.ini` na **raiz**
  (arquivos do pacote original do módulo — não incluídos neste
  repositório; o zip do módulo está anexado à release)
- **XBGuard** instalado no console, para carregar o módulo

## Instalação e uso

1. Instale o APK da [release](../../releases). O Android vai avisar sobre
   "fonte desconhecida" — é normal para APK fora da Play Store.
2. Abra o **Xtream** e anote o **IP do celular** mostrado grande no
   topo do app (toque nele pra copiar).
3. Edite o `PERFORMER-AV.ini` no pendrive: defina `PC_IP` com o **IP do
   seu celular** (apesar do nome `PC_IP`, é o IP do celular que vai aqui).
4. Coloque `Xbox360Stream.xex` e `PERFORMER-AV.ini` soltos na **raiz do
   pendrive** e plugue o pendrive no Xbox.
5. Abra o jogo que você quer gravar. Deixe o app aberto na tela
   "Aguardando o Xbox..." (o log mostra
   `Escutando em 0.0.0.0:36000, aguardando Xbox...`).
6. No **XBGuard**, abra o *module loader* e carregue o
   `Xbox360Stream.xex` **já dentro do jogo**.

   > ⚠️ **Importante:** o `Xbox360Stream.xex` é um **módulo**
   > (*load module*), não um jogo. Ele **não funciona como plugin do
   > DashLaunch** (colocar em slot de plugin foi testado e não conecta)
   > e clicar nele no Aurora/XeXMenu não faz nada. O único caminho que
   > funciona é carregar pelo *module loader* do **XBGuard**, já dentro
   > do jogo, com o app do celular aguardando a conexão.

7. Em poucos segundos o app mostra "Xbox conectado", com imagem e som.
   Toque em **● GRAVAR** para salvar o MP4 em `Movies/360Stream`.

## Presets de qualidade

| Preset | Quando usar |
|---|---|
| Dinâmico 30 | Padrão — comece por ele |
| Equilibrado 640×480 · 30 FPS | Estável |
| 640×480 · 60 FPS | Mais fluido; pesa mais no jogo e na rede |
| Leve Q45 | Jogo pesado ou imagem falhando |
| Qualidade 640×480 · 30 FPS Q75 | Imagem mais nítida; pesa mais |
| Qualidade 640×480 · 60 FPS Q75 | Mais nítido e fluido; o mais pesado |
| Muito leve 426×320 Q40 | Jogo pesado ou Wi-Fi fraco |
| Batata 320×240 Q35 | Wi-Fi mais fraco / jogos mais pesados |

## Encerrando

- Para uma pausa rápida, use **⏸ Pausar** — a conexão continua ativa.
- **Preparar p/ fechar** encerra a captura no módulo. Espere a mensagem
  "✅ Seguro descarregar o XEX agora". Para voltar a usar, é preciso
  **reiniciar o Xbox** e carregar o módulo de novo já dentro do jogo —
  o XBGuard não tem botão de descarregar, e carregar o módulo por cima
  do que já está residente não reconecta.

## Limitações conhecidas

- **Trocar de jogo perde a conexão.** Abrir ou trocar de jogo com o
  módulo já carregado trava a captura e derruba a conexão; tocar em um
  preset não destrava. Recuperação: reiniciar o Xbox, abrir o jogo novo
  e carregar o módulo de novo já dentro dele. Dentro de um mesmo jogo, a
  captura roda de forma estável por minutos.
- **Jogo muito pesado pode engasgar** — o console captura e comprime a
  imagem enquanto roda o jogo. Use **Leve Q45**, **Muito leve** ou
  **Batata**.
- A qualidade é a de uma captura local de 640×480, não a de uma
  capturadora HDMI.

## Solução de problemas

- O `PC_IP` do `.ini` precisa ser o IP que o app mostra **na hora** —
  o IP do celular pode mudar ao reconectar no Wi-Fi.
- Xbox e celular precisam estar no mesmo roteador. Desligue os dados
  móveis do celular e, se o roteador tiver, o "isolamento de
  clientes/AP isolation".
- Não use o `.xex` como plugin do DashLaunch: assim ele não conecta.
  Carregue pelo *module loader* do XBGuard, dentro do jogo.
- Confira o log do app: `Escutando em 0.0.0.0:36000` significa que o
  app está pronto; `Conexão aceita de ...` significa que o Xbox chegou
  ao celular.

## Compilando a partir do código

Java puro, sem Gradle/AndroidX. Requer OpenJDK 17 e Android SDK
(`platforms;android-34`, `build-tools;34.0.0`) em `~/android-sdk`
(ou definido em `$ANDROID_SDK_ROOT`):

```bash
./build.sh
```

O script gera uma chave de assinatura local (`debug.keystore`) se ela
não existir. APKs compilados por você terão assinatura diferente da
release oficial e não instalam por cima dela sem desinstalar antes.

Teste de protocolo sem console (simulador do módulo na JVM):

```bash
javac -encoding UTF-8 -d /tmp/teste src/br/xtream/app/Protocol.java tests/HostReceiver.java
java -cp /tmp/teste HostReceiver 36001 &
python3 tests/simulador_xex.py 127.0.0.1 36001
```

## Créditos

- Módulo `Xbox360Stream.xex` / PERFORMER-AV: créditos — **não achei**
  o autor original.
- O Xtream é um port não-oficial, feito por fã, do viewer de PC do
  360Stream/PERFORMER-AV para Android. Não é afiliado à Microsoft.
