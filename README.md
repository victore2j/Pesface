# PES Face Studio 3D — versão 1.6.0

## Novo: espelhamento de geometria 3D
- Botão **Espelhar geometria 3D no eixo X** na tela principal.
- Cria uma cópia espelhada da malha original em torno do centro X do bounding box.
- Reflete as coordenadas U (1-U) da cópia e inverte a ordem dos triângulos para preservar a orientação das faces.
- Mantém a malha original e a cópia espelhada no mesmo OBJ; exporte o OBJ para salvar.

## Limitações
- A ferramenta duplica a malha inteira. Para simetrizar corretamente uma face completa, o OBJ de entrada deve representar apenas uma metade da face, caso contrário haverá sobreposição de geometria.
- Não faz soldagem automática de vértices na linha central nem reconstrói normais/materiais/grupos originais.
- A função ainda não foi validada por compilação Android neste ambiente. O código de transformação de OBJ é independente de Android e pode ser testado com Kotlin/JVM.


## v1.7.0 — soldagem central e normais OBJ
- Adicionada soldagem dos vértices próximos ao plano central X, com tolerância proporcional à largura do modelo.
- UVs não são fundidas, preservando costuras de textura. Triângulos degenerados após a soldagem são descartados.
- Exportação OBJ agora gera normais suaves por vértice (`vn`) e referências `v/vt/vn`.
- A soldagem atua apenas na emenda central; não é uma ferramenta geral de soldagem de toda a malha.
- Ainda é necessário validar a compilação Android e testar em aparelho.


## v1.8.0 — pintura UV simétrica em tempo real
- Novo controle no Editor UV 2D para ativar/desativar pintura espelhada em U=0,5.
- Cada pincelada aplica cor/opacidade nos dois lados da textura, em posições U e 1-U.
- A simetria é aplicada enquanto o usuário pinta e mantém os UVs e a geometria sem alterações.
- Limitação: a ferramenta espelha pintura da textura; não é uma edição simétrica de vértices 3D.


## v1.9.0 — correção de simetria da geometria
- Adicionado comando para procurar pares de vértices em lados opostos do plano central X e ajustar suas posições de forma simétrica.
- Mantém índices de faces e coordenadas UV; vértices sem par próximo permanecem inalterados.
- Operação manual e não destrutiva para o arquivo original: exporte o OBJ corrigido para gravar o resultado.


## Gerar APK automaticamente na nuvem (sem instalar Python ou Android Studio)

Este projeto inclui o workflow `.github/workflows/android-apk.yml`, que compila um APK de depuração usando GitHub Actions.

1. No celular, abra https://github.com/ e entre/crie sua conta.
2. Crie um repositório novo (pode ser privado) chamado `PESFaceStudio3D`.
3. Extraia este ZIP e envie **o conteúdo da pasta `pes15`** para a raiz do repositório. A pasta `.github/workflows` precisa ser enviada junto; no GitHub, confirme que o arquivo aparece em `.github/workflows/android-apk.yml`.
4. Abra a aba **Actions** do repositório e selecione **Build PES Face Studio 3D APK**.
5. Toque em **Run workflow**. Também haverá compilação automática quando você enviar alterações para `main` ou `master`.
6. Quando o trabalho terminar com marca verde, abra a execução e baixe o artefato **PESFaceStudio3D-debug-apk**.
7. Extraia o ZIP do artefato e instale `app-debug.apk` no Android. Se o Android pedir, permita instalação de apps dessa fonte.

O APK gerado pelo workflow é um APK **debug**, instalável para testes, não uma versão assinada para publicação na Play Store. O resultado só existe depois que o GitHub Actions concluir a compilação com sucesso. Se houver falha, abra o log da etapa vermelha e compartilhe a mensagem para correção.
