# ART Translator

Aplicativo Android para extrair texto de imagens de mangá e traduzi-lo para português.

## Versão 0.1.0

- Kotlin + Jetpack Compose.
- Seleção de imagem pela galeria do Android.
- OCR com Google ML Kit para japonês, coreano, chinês e inglês.
- Tradução do texto extraído para português com Google ML Kit Translate.
- Interface em português, tema escuro e detalhes violeta.
- Modelos de tradução baixados sob demanda pelo ML Kit.


## Desenvolvimento do modo flutuante (0.2.0-dev)

Na branch `feature/floating-overlay-reader` foi adicionada a base do botão flutuante:
- Serviço Android em primeiro plano com notificação persistente.
- Botão flutuante arrastável e menu compacto.
- Solicitação da permissão Android para sobrepor outros aplicativos.
- Seleção simples do idioma no menu.
- Solicitação explícita de consentimento MediaProjection pelo Android.
- Serviço separado de captura em primeiro plano, com notificação persistente e liberação dos recursos ao encerrar.

**Ainda não é um tradutor sobreposto funcional.** A autorização MediaProjection e a estrutura inicial do serviço de captura foram adicionadas. O serviço agora encaminha os quadros capturados ao ML Kit para OCR em japonês, coreano ou chinês e solicita a tradução para português. O resultado é sinalizado internamente e o estado aparece na notificação; ainda não há renderização da tradução sobre os balões nem remoção do texto original. O modo automático também é apenas um controle visual nesta etapa.

## Limitações desta versão

A tradução é exibida em cartões abaixo da imagem. O aplicativo **ainda não** apaga o texto original, redesenha os balões, nem insere a tradução dentro da imagem. Também não possui histórico de páginas.

A primeira utilização de cada idioma pode exigir internet para baixar os modelos de OCR/tradução. A disponibilidade offline depende de os modelos já estarem baixados. Depois do download, os recursos do ML Kit podem funcionar localmente, conforme disponibilidade do modelo no aparelho.

## Requisitos

- Android 8.0 (API 26) ou superior.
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

O código foi enviado ao repositório. A compilação real depende da execução do GitHub Actions; não considere o APK pronto até o workflow terminar com sucesso e o artefato aparecer na execução.
