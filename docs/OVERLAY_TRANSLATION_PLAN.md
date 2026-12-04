# ART Translator — tradução visual dentro dos balões

## Decisão aprovada
A tradução deve substituir visualmente a escrita original dentro dos balões (opção 1), mantendo a arte da página e o leitor aberto.

## Fluxo-alvo
1. O usuário concede a permissão de sobreposição e inicia a captura de tela pelo consentimento oficial do Android.
2. Um botão flutuante discreto e arrastável fica disponível sobre o leitor.
3. Um toque abre o menu compacto: Traduzir tela, Automático, Idioma e Configurações.
4. Ao traduzir, o app captura a tela, detecta regiões de texto e executa OCR para japonês, coreano, chinês ou inglês.
5. O motor traduz os segmentos para português e usa as caixas OCR como aproximação da região do balão.
6. A camada visual cobre a caixa de texto original e posiciona a tradução na mesma região. A versão atual estima uma cor sólida pela mediana de pixels no perímetro; inpainting e reconstrução de fundos ilustrados continuam pendentes.
7. O usuário pode ocultar as traduções e voltar ao original sem fechar o leitor.

## Estratégia de implementação
- Manter a interface principal mínima: permissões, idioma e estado do serviço.
- Usar serviço em primeiro plano para captura MediaProjection, com notificação persistente e controles claros de parar.
- Usar janela TYPE_APPLICATION_OVERLAY apenas após autorização explícita do Android.
- Processar uma captura por solicitação; modo automático terá intervalo configurável e limite de carga térmica/memória.
- Priorizar o Galaxy A14 (4 GB): reduzir resolução de processamento quando necessário, liberar bitmaps e fechar recognizers/translators.
- Não enviar imagens para servidores por padrão. Modelos offline podem exigir download inicial.
- Preservar proporção e arte; evitar cobrir linhas, rostos ou efeitos sonoros sem confiança suficiente.

## Limitações técnicas importantes
- OCR fornece caixas de texto, não necessariamente o contorno exato de cada balão.
- Cobrir texto com um retângulo branco é aceitável apenas em regiões claras simples; não é substituto de inpainting.
- A reconstrução de fundos ilustrados, texto vertical e balões com múltiplas colunas exigirá validação com páginas reais.
- Captura de tela e sobreposição dependem de permissões do Android e podem ser bloqueadas por aplicativos com conteúdo protegido (FLAG_SECURE).
- A versão de desenvolvimento 0.2.0-dev já possui captura MediaProjection, OCR/tradução e camada flutuante experimental. A substituição ainda é aproximada: não identifica contornos de balões nem reconstrói fundos ilustrados.

## Referência fornecida
O APK MangaTranslator-9.3.apk foi inspecionado em nível de conteúdo do pacote. Foram encontrados recursos OCR, incluindo modelos ONNX de reconhecimento e dados Tesseract para japonês e chinês. A integração desses recursos exige identificar licenças, formatos, tamanho e compatibilidade Android antes de incorporá-los; a presença dos arquivos no APK não prova que possam ser reutilizados diretamente.
