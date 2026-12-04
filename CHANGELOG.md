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
