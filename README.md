# Xtream — Xbox 360 no celular (v1.1)

Assista e grave a tela do seu **Xbox 360 RGH** direto no celular Android,
**sem placa de captura e sem PC**.

O Xtream é um port para Android do viewer de PC do
360Stream/PERFORMER-AV: o módulo `Xbox360Stream.xex` captura tela + áudio
no console e envia pela rede local; o celular recebe, mostra ao vivo e
grava em MP4 (H.264 + AAC) com um toque.

Testado em um Xbox 360 RGH de verdade: 640×480 a ~24 FPS com áudio,
gravação MP4 funcionando — inclusive duas gravações seguidas.

> Esta é a versão pública **v1.1**

## Requisitos

- Xbox 360 **RGH**
- Celular Android e Xbox na **mesma rede** (mesmo Wi-Fi/roteador; cabo de
  rede no Xbox ajuda)
- Pendrive com `Xbox360Stream.xex` + `PERFORMER-AV.ini` na **raiz**
  (arquivos do pacote original do módulo — não incluídos neste repo)
- **XBGuard** no console, para carregar o módulo

## Como usar

1. Instale o APK da [release](../../releases) (o Android vai avisar sobre
   "fonte desconhecida" — é normal para APK fora da Play Store).
2. Abra o **Xtream** e veja o **IP do celular** no topo do app.
3. Edite o `PERFORMER-AV.ini` no pendrive: `PC_IP` = IP do seu celular.
4. Coloque `Xbox360Stream.xex` e `PERFORMER-AV.ini` soltos na **raiz do
   pendrive** e plugue no Xbox.
5. Abra o jogo que você quer gravar e deixe o app aberto em
   "Aguardando o Xbox..." (o log mostra
   `Escutando em 0.0.0.0:36000, aguardando Xbox...`).
6. No **XBGuard**, abra o *module loader* e carregue o
   `Xbox360Stream.xex` **já dentro do jogo**.

   > ⚠️ O `.xex` é um **módulo** (load module), não um jogo e **não
   > funciona como plugin do DashLaunch** — colocar ele num slot de
   > plugin foi testado e **não conecta**. O único caminho que
   > funciona é carregar pelo *module loader* do **XBGuard**, já
   > dentro do jogo, com o app do celular aguardando. Clicar nele no
   > Aurora/XeXMenu também não faz nada.

7. Em poucos segundos o app mostra "Xbox conectado", com imagem e som.
   Aperte **● GRAVAR** para salvar o MP4 em `Movies/360Stream`.

### Presets de qualidade

| Preset | Quando usar |
|---|---|
| Dinâmico 30 | Padrão — comece por ele |
| 640×480 · 30 FPS | Estável |
| 640×480 · 60 FPS | Mais fluido, pesa mais no jogo/rede |
| Leve Q45 | Jogo pesado ou imagem falhando |

### Fechando

Aperte **Preparar p/ fechar** e espere
"✅ Seguro descarregar o XEX agora". Isso encerra o stream no módulo:
para voltar, reinicie o Xbox e carregue o módulo de novo (o XBGuard não
tem botão de descarregar). Para uma pausa rápida, use **⏸ Pausar** — ele
não mata a conexão.

## Limitações conhecidas

- **Trocar de jogo perde a conexão.** Abrir/trocar de jogo com o módulo
  já carregado trava a captura e derruba a conexão; tocar em um preset
  não destrava. Recuperação: reiniciar o Xbox, abrir o jogo novo e
  carregar o módulo de novo já dentro dele. Dentro do jogo, a captura
  roda lisa por minutos.
- **Jogo muito pesado pode engasgar** — o console captura e comprime a
  imagem enquanto roda o jogo. Use o preset **Leve Q45**.
- Sem placa de captura e sem PC — mas também sem milagre: a qualidade é
  a de um stream local de 640×480, não a de uma capturadora HDMI.

## Se não conectar

- `PC_IP` do `.ini` precisa ser o IP que o app mostra **na hora**
  (o IP do celular pode mudar ao reconectar no Wi-Fi).
- Xbox e celular no mesmo roteador; desligue dados móveis e
  "isolamento de clientes/AP isolation" se houver.
- Não use o `.xex` como plugin do DashLaunch — assim ele não conecta.
  Carregue pelo *module loader* do XBGuard, dentro do jogo.
- Olhe o log do app: `Escutando em 0.0.0.0:36000` = app pronto;
  `Conexão aceita de ...` = o Xbox chegou no celular.

## Compilando

Java puro, sem Gradle/AndroidX. Requer OpenJDK 17 e Android SDK
(`platforms;android-34`, `build-tools;34.0.0`) em `~/android-sdk`
(ou `$ANDROID_SDK_ROOT`):

```bash
./build.sh   # gera ~/workspace/your_files/Xtream-v1.1-publico.apk
```

O script gera uma chave de assinatura local (`debug.keystore`) se ela
não existir — APKs compilados por você terão assinatura diferente da
release oficial e não instalam por cima dela sem desinstalar antes.

Teste de protocolo sem console (simulador do XEX na JVM):

```bash
javac -encoding UTF-8 -d /tmp/teste src/br/xtream/app/Protocol.java tests/HostReceiver.java
java -cp /tmp/teste HostReceiver 36001 &
python3 tests/simulador_xex.py 127.0.0.1 36001
```

## Créditos

Créditos do módulo Xbox360Stream/PERFORMER-AV: não achei o autor. Se for você, chama aí que eu coloco seu nome.

O Xtream é um port não-oficial, feito por fã, do viewer de PC para
Android. Requer Xbox 360 RGH na mesma rede. Versão de teste (v1.1).
