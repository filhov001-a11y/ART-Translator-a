# Changelog

## 0.1.0 — primeira versão

- Estrutura inicial Android com Kotlin e Jetpack Compose.
- Interface escura com detalhes violeta e textos em português.
- Seleção de imagens da galeria.
- OCR para japonês, coreano, chinês e inglês usando ML Kit.
- Tradução do texto reconhecido para português.
- Exibição separada do texto original e da tradução.
- Workflow do GitHub Actions para gerar APK debug.

### Ainda não incluído

- Substituição do texto diretamente dentro dos balões.
- Remoção/inpainting do texto original.
- Histórico de traduções.


## Próxima etapa — tradução em sobreposição

- Decisão aprovada: substituir visualmente o texto original dentro dos balões.
- Especificação do fluxo flutuante, captura de tela, OCR, tradução e limitações documentada em `docs/OVERLAY_TRANSLATION_PLAN.md`.
- A implementação do serviço de sobreposição e da reconstrução de fundos ainda está pendente.

## 0.2.0-dev — base do menu flutuante

- Criado serviço Android para exibir botão flutuante arrastável.
- Adicionado menu compacto com traduzir tela, modo automático, idioma e configurações.
- Adicionada solicitação da permissão Android para sobrepor outros aplicativos.
- Incluído controle para ativar e desativar o botão flutuante.
- A captura da tela e a substituição do texto nos balões ainda não estão implementadas.


## 0.2.0-dev — base de captura autorizada

- Adicionada solicitação de consentimento de captura via MediaProjection.
- Criado serviço de captura em primeiro plano com o tipo `mediaProjection`.
- Adicionada notificação persistente durante a captura.
- Adicionado encerramento da captura e liberação de VirtualDisplay/ImageReader.
- Nesta etapa os frames são recebidos e descartados; OCR da tela e tradução sobreposta ainda não foram conectados.


## 0.2.0-dev — OCR e tradução da captura

- Ligado o fluxo de frames MediaProjection ao ML Kit.
- Adicionado OCR específico para japonês, coreano e chinês.
- Adicionado envio do texto reconhecido ao ML Kit Translate com destino português.
- O idioma selecionado na tela principal é passado ao serviço de captura.
- O resultado é emitido como broadcast interno e o serviço atualiza a notificação.
- Ainda pendente: apresentar a tradução como camada sobre a tela, detectar regiões/balões, preservar onomatopeias e reconstruir o fundo.


## 0.2.0-dev — primeira camada de tradução flutuante

- O OCR agora envia blocos traduzidos e suas coordenadas de tela ao serviço flutuante.
- O serviço flutuante desenha caixas de tradução sobre as regiões reconhecidas.
- Adicionada limitação de frequência do OCR e deduplicação por conteúdo para reduzir trabalho repetido.
- Adicionada heurística conservadora para manter possíveis onomatopeias curtas sem tradução.
- A composição ainda usa fundo claro simples; reconstrução/inpainting dos balões e preservação perfeita da arte continuam pendentes.
- A validação final depende do GitHub Actions e de teste em aparelho Android real.

- A cor de fundo de cada região é estimada por amostragem de pixels ao redor da caixa OCR.
- A camada de tradução é limpa quando o OCR deixa de encontrar texto ou quando a captura termina.

- O modo automático do menu agora pausa e retoma o processamento da captura; ao pausar, as traduções visíveis são removidas.
- A escolha de idioma no menu flutuante é salva e reutilizada na próxima sessão de captura.
- A captura também aceita inglês quando selecionado na tela principal.

- O início da captura agora exige a permissão de sobreposição para evitar uma sessão sem camada visual.
- O menu flutuante oferece inglês como idioma adicional e verifica falhas ao adicionar suas janelas.
- As ações Configurações e Encerrar tradução agora abrem a tela principal e encerram a captura de fato.
- A estimativa de cor do fundo usa amostras distribuídas pelo perímetro da caixa OCR e mediana por canal.

- A posição do botão flutuante agora é salva entre sessões e o arraste é limitado aos limites da tela.

- O APK foi otimizado para empacotar apenas bibliotecas ARM64, reduzindo o tamanho para o Galaxy A14 e outros aparelhos ARM64.
