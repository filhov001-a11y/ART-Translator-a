# ART Translator

Aplicativo Android para traduzir texto de mangás e conteúdo exibido na tela para português.

## Versão em desenvolvimento 0.2.0-dev

- Kotlin + Jetpack Compose.
- Seleção de imagem pela galeria do Android.
- OCR com Google ML Kit para japonês, coreano, chinês e inglês.
- Tradução do texto extraído para português com Google ML Kit Translate.
- Interface em português, tema escuro e detalhes violeta.
- Modelos de tradução baixados sob demanda pelo ML Kit.


## Desenvolvimento do modo flutuante (0.2.0-dev)

Na branch `feature/floating-overlay-reader` foi adicionada a base do botão flutuante:
- Serviço Android em primeiro plano com notificação persistente.
- Botão flutuante arrastável, com posição salva entre sessões, e menu compacto.
- Solicitação da permissão Android para sobrepor outros aplicativos.
- Seleção de idioma no menu (japonês, coreano, chinês e inglês), salva para a próxima captura.
- Solicitação explícita de consentimento MediaProjection pelo Android.
- Serviço separado de captura em primeiro plano, com notificação persistente e liberação dos recursos ao encerrar.

**Sobreposição experimental implementada na branch de desenvolvimento.** O serviço de captura encaminha os quadros ao ML Kit, reconhece blocos em japonês, coreano, chinês ou inglês, traduz cada bloco para português e envia texto + coordenadas ao serviço flutuante. O serviço desenha caixas nas regiões reconhecidas, usando uma cor de fundo estimada a partir dos pixels ao redor do texto, com a tradução por cima. O processamento limita a frequência dos quadros, evita repetir traduções e limpa a camada quando o texto some ou a captura é encerrada. Há uma heurística para preservar possíveis onomatopeias curtas.

## Limitações desta versão

A sobreposição atual é uma primeira composição geométrica: caixas cobrem as regiões OCR e exibem a tradução. A cor de preenchimento é estimada pela mediana de amostras no perímetro da região. Ainda não há inpainting nem recuperação precisa do desenho/textura do balão. O posicionamento pode variar conforme barras do sistema, rotação, escala e layout do aplicativo de origem. A heurística de onomatopeias não é perfeita e pode preservar algumas falas curtas. O modo automático do menu pausa/retoma o processamento contínuo, e a escolha de idioma do menu é salva para a próxima captura. Também não há histórico de páginas.

A primeira utilização de cada idioma pode exigir internet para baixar os modelos de OCR/tradução. A disponibilidade offline depende de os modelos já estarem baixados. Depois do download, os recursos do ML Kit podem funcionar localmente, conforme disponibilidade do modelo no aparelho.

## Requisitos

- Android 8.0 (API 26) ou superior, em aparelhos ARM64 (arm64-v8a).
- Android SDK 35 para compilar.
- JDK 17.
- Gradle 8.9 (configurado no workflow do GitHub Actions).

## Gerar APK pelo GitHub usando o celular

1. Abra a aba **Actions** deste repositório.
2. Se solicitado, habilite GitHub Actions.
3. Selecione **Android Debug APK**.
4. Toque em **Run workflow** e confirme.
5. Aguarde o workflow terminar com status verde (**Success**).
6. Abra a execução concluída e baixe o artefato **ART-Translator-debug-apk**.
7. Extraia o ZIP do artefato e instale o arquivo `app-debug.apk` no Android.

Também há build automático quando alterações são enviadas para a branch `main`.

## Estrutura

- `app/`: aplicativo Android.
- `.github/workflows/android-build.yml`: compilação automatizada.
- `CHANGELOG.md`: histórico de versões.

## Privacidade

A seleção de imagem é feita pelo seletor de arquivos do Android. O OCR é processado pelo ML Kit no dispositivo. A tradução pode exigir o download de modelos do ML Kit. Esta versão não possui conta, servidor próprio ou sincronização de imagens.

## Estado de validação

O código foi enviado ao repositório. O workflow GitHub Actions é iniciado automaticamente a cada push nesta branch. Não considere o APK pronto até a execução terminar com sucesso e o artefato aparecer. Ainda é necessário validar o posicionamento e a legibilidade em um aparelho Android real; não há teste físico confirmado.
