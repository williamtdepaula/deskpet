# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Estado do projeto

Pet virtual de desktop (pato, shih tzu ou gato em pixel art) que também é assistente pessoal, usando `claude -p` como cérebro. MVP no macOS; há uma versão Windows beta (`:platform:windows`, escolhida em `Modules.kt`), construída pelo workflow `.github/workflows/windows.yml`. A arquitetura precisa aceitar Android depois sem refatorar o core.

As 9 etapas do MVP estão implementadas. No Windows faltam voz para texto e percepção de digitação. Fora do escopo: Android, wake word (só `NoOpWakeWordDetector`), ONNX local, andar sobre janelas e `CaretSensor` real (fase 2). Limitações conhecidas estão no `README.md`.

## Comandos

```bash
./gradlew build
```
```bash
./gradlew desktopTest
```
```bash
./gradlew :core:pet:desktopTest --tests "*BehaviorSelectorTest*"
```
```bash
./gradlew :app:desktop:createDistributable
```
```bash
open app/desktop/build/compose/binaries/main/app/DeskPet.app
```

- A task de teste é `desktopTest` (o target é `jvm("desktop")`). Não há linter configurado.
- Ícone do app: `python3 tools/app_icon.py` gera `app/desktop/icon.icns`.
- Microfone exige `com.apple.security.device.audio-input` em `app/desktop/entitlements.plist` (o app usa hardened runtime).
- Teste voz pelo `.app`, não por `:app:desktop:run`: o TCC do macOS exige as chaves do `Info.plist` do app.
- `ScreenshotTest` renderiza as telas em `app/desktop/build/screenshots/`, para conferir a UI sem abrir o app.
- O app é de instância única (feche pela barra de menus antes de reabrir) e grava banco e `app.log` em `~/Library/Application Support/PetAssistente/`.
- Regenerar os assets (Python + Pillow): `python3 tools/gen_sprites.py assets`. Só as casinhas (sem Pillow): `python3 tools/house_art.py assets`.

- O `README.md` é em inglês; os instaladores publicados ficam na raiz (`DeskPet-macOS-arm64.dmg`, `DeskPet-Windows-x64.msi`).

## Stack

Kotlin Multiplatform + Compose Multiplatform (só target desktop/JVM por enquanto), Gradle com version catalog e convention plugins em `build-logic`, Coroutines/Flow, Koin, SQLDelight. Integração nativa do macOS via JNA, isolada em `:platform:macos`. Versões em `gradle/libs.versions.toml`. Antes de usar APIs dessas libs, consulte docs atuais (ctx7).

## Arquitetura (regras obrigatórias)

- **MVVM** com fluxo unidirecional: ViewModels expõem `StateFlow<UiState>` imutável; a UI só renderiza e envia eventos.
- **Clean Architecture**: `:core:domain` é Kotlin puro (sem framework/plataforma) e contém entidades e ports: `Brain`, `MemoryRepository`, `PetStateRepository`, `SpeechToText`, `TextToSpeech`, `ScreenSensor`, `InputSensor`, `WindowSensor`, `Clock`, `Random`, etc.
- **Módulos só conversam via interfaces.** Nenhum módulo depende de implementação concreta de outro; as implementações são ligadas **apenas** nos módulos Koin de `:app:desktop`. Injeção por construtor, nunca `get()`/service locator dentro das classes.
- O pet anda num plano 2D (a tela toda, abaixo da barra de menus): `Body.position` é o ponto dos pés e `Body.height` só serve para pulos.
- O chat guarda várias conversas (`ChatRepository`); mudanças no banco exigem um arquivo de migração `.sqm` além do `Pet.sq`.
- Lógica central como funções puras: `NeedsSimulator.simulate(state, elapsed)` (baseado em Δt, sem polling; o tempo com o app fechado é aplicado ao abrir), `MoodEngine` (histerese + aleatoriedade), `BehaviorSelector` (utility AI com cooldowns), composição de efeitos.
- Testes com **fakes escritos à mão**, sem framework de mock. `Clock` e `Random` sempre injetados para testes determinísticos.

Todo módulo depende **só** de `:core:domain` (exceto `:app:desktop`, que liga tudo em `Modules.kt`). Por isso interfaces como `PetRuntime`, `BrainRouter` e `ConversationUseCase` ficam no domain. O domain usa `kotlinx-coroutines-core` e nada mais. Plugins de convenção em `build-logic`: `pet.kmp.library` e `pet.kmp.compose`.

Fluxo principal: `DefaultPetRuntime` (`:core:pet`) é o dono do pet vivo. Um timer de 1s cuida de necessidades, humor, digitação, modo quieto e troca de comportamento; a física só anda quando a UI chama `advance(dt)` enquanto `snapshot.isMoving`. UI e conversa só falam com ele via `PetInput`/`PetSnapshot`.

### Cérebro

- A IA é opcional (`Settings.aiProvider`, padrão `NONE`; `applyAiDefault` liga o Claude ao abrir se o comando existir e nada tiver sido escolhido; na UI ele se chama "Claude"). Sem ela o app é só o pet: `ChatViewModel` não abre chat nem microfone, o atalho de falar não é registrado, "Conversar" some dos menus e `ClaudeCodeBrain` devolve `null`. Um provedor novo é um valor em `AiProvider` mais um `Brain` que confere se é o escolhido.
- `BrainChain` é uma chain of responsibility: `Brain.handle(request): Result?`, `null` = passa adiante. Ordem: `QuickCommandBrain` (regex determinístico, ex. "abrir <app>" → `open -a`) → `ClaudeCodeBrain`.
- `ClaudeCodeBrain` roda `claude -p --output-format json --safe-mode --tools ""` pelo `ProcessRunner` (fakeável), com o texto via stdin e sem credenciais de API no ambiente (usa a assinatura). Confira flags com `claude --help`.
- O Claude **não tem ferramentas**: ele só propõe uma `action` no JSON. `DefaultConversationUseCase` é o único portão (ação destrutiva vira `NeedsConfirmation`) e `MacActionExecutor` limita arquivos à pasta pessoal e manda substituídos ao Lixo. Mantenha essa separação.
- Clima: `WeatherService` (`:weather:openmeteo`, cache de 30 min, só a cidade das configurações sai do Mac). O runtime vira cada leitura nova em `PetEvent.WeatherFelt`; `QuickCommandBrain` responde hora e clima sem o Claude, e o `ClaudeCodeBrain` leva ambos no prompt.
- **Nunca chamar o Claude só para atualizar humor** (economiza a cota); o mood só muda via `mood_hint` de respostas a pedidos reais.
- Ações destrutivas (deletar/mover/sobrescrever arquivos) exigem confirmação explícita na UI.
- Toda requisição vai para `request_log` (texto, brain que resolveu, ação, sucesso). "Lembre que..." grava em `memories` (busca por palavra-chave; interface `Embedder` preparada para vetores).

### Janela do pet e performance

- Pet, casinha, comida e balão são `ComposeWindow` do tipo `UTILITY` (viram NSPanel), ajustadas por `MacOverlayWindowStyler`, que as encontra **pelo título** e roda na main queue do AppKit via JNA. `type` precisa ser definido antes de a janela existir.
- Janela pequena do tamanho do sprite que se move junto com o pet: transparente, sem borda, sempre no topo, **não ativável** (nunca rouba foco), fora do Dock e do Cmd+Tab (`LSUIElement`). Só cresce temporariamente para efeitos/pulo.
- Modo quieto (manual, ou automático em tela cheia, Não Perturbe e compartilhamento de tela) só bloqueia sons: chamados, narração e notificações. O pet, o chat e as ações continuam normais. Quem desliga tudo é o "Pausar/ocultar" (`PetSnapshot.paused`): nada aparece, soa ou escuta; só o ícone da barra de menus fica, para voltar.
- 60fps só enquanto se move; parado, usa o fps do sprite. CPU ~0% em idle. Cursor amostrado a ~20Hz só quando algum comportamento precisa.
- `InputSensor` usa contadores do `CGEventSource`: sabe quantas teclas, **nunca quais**, e não exige Acessibilidade (o atalho global via Carbon também não). `WatchTyping` nunca cobre o caret nem o texto.

## Assets

- `assets/sprites/{duck,dog,cat}.png + .json`: células 32x32, uma linha por animação. O JSON tem `frameWidth/Height`, `facing: "right"`, `groundY` (linha do pé), `signatureAction` (pato `peck`, cachorro `sniff`, gato `stalk`, desenhada na linha `signature`) e `animations: {nome: {row, frames, fps, loop}}`. Espelhar horizontalmente ao andar para a esquerda.
- `assets/effects/effects.png + .json`: células 32x24 em `effects: {nome: {row, frames, fps, loop}}`. Âncora: canto superior esquerdo em `(petX, petY - 20)` na escala do sprite.
- `assets/props/props.json`: casinhas 48x40, comida e potes 16x16, âncora `bottom-center`.
- `assets/sounds/{duck,dog,cat}.wav` (sem silêncio nas pontas; originais em `tools/sounds_originais/`): tocados no lugar de cada onomatopeia da resposta (`spokenParts`), mesmo com a narração desligada, e como chamados espontâneos (a 20% do volume ao caminhar). Com narração, `SayTextToSpeech` junta sons e falas num arquivo só para não haver pausa. Vêm do Pixabay (Pixabay Content License; créditos no `README.md`); os originais em `tools/sounds_originais/` ficam fora do git.
- `assets/icons/{animal}_tray.png` (+`@2x`): ícone 16x16 da menu bar.
- `{animal}_toy.png` (16x16, arte em `tools/toy_art.py`, roda sem Pillow) é o brinquedo arremessável; a janela `pet-toy` fica à frente do pet.
- Andar, correr, pular, emoções e truques extras ficam em `tools/extra_anims.py` e entram nas sheets abaixo das linhas originais. `gen_sprites.py` usa `tools/pixel_image.py` quando não há Pillow. Quais usar em cada humor está em `Repertoire.kt` (`:core:pet`).
- Renderizar com nearest neighbor; só abaixo de 1 pixel de tela por pixel do sprite (nível 1x) a imagem é suavizada, senão os olhos somem. O tamanho na tela é o nível escolhido (1x, 2x, 3x) vezes `MODEL_SHRINK` (0,7); a velocidade segue o nível. Carregar a sheet uma vez e recortar frames sem alocar por frame; animação dirigida por `withFrameNanos`.
- Pares animação+efeito de referência (ver `preview.html`): `sad+rain`, `tantrum+anger` (`storm` quando furioso), `happy+sun`, `petted+hearts`, `sleep+zzz`, `grumpy+smoke`, `think+think`, `listen+waves`, `bored+bubble`, `confused+question`, `surprised+exclaim`, `excited+sparkles`, `dragged+sweat`.
- Para ajustar arte, edite `tools/gen_sprites.py` (casinhas: `tools/house_art.py`) e regenere, em vez de editar os PNGs à mão.
