# Credenciais e proteção de escritas

`/api/**` exige HTTP Basic em cada requisição. Configure `APP_OPERATOR_USERNAME`
e `APP_OPERATOR_PASSWORD_HASH`, além de `APP_VIEWER_USERNAME` e
`APP_VIEWER_PASSWORD_HASH`, no ambiente antes de iniciar. Os nomes devem ser
distintos, inclusive ignorando maiúsculas/minúsculas. O hash deve usar BCrypt
com custo entre 10 e 16. Não use uma senha em texto puro nesse campo. A aplicação
não gera senha padrão e falha na inicialização com configuração ausente ou inválida.
O hash é um segredo: não o versione nem cole em logs. Os testes têm credenciais
exclusivas no perfil `test`, sem fallback em produção.

Gere o hash com `BCryptPasswordEncoder` do Spring Security ou um utilitário confiável
que aceite senha interativamente, por exemplo `htpasswd -nBC 12 usuario` do Apache
HTTP Server. Nesse caso, copie somente a parte depois de `usuario:` para a variável.
Não passe a senha na linha de comando. Nomes de usuário têm até 100 caracteres,
sem espaços nem `:`. Use HTTPS fora do desenvolvimento local: Basic não cifra a senha.

CSRF permanece habilitado. Antes de um POST ou PATCH, consulte `GET /api/csrf`
com as credenciais, preserve o cookie de sessão e envie o token no cabeçalho cujo
nome foi retornado. Cookies de sessão não substituem as credenciais; guardam apenas
o estado de CSRF. Uma sessão expirada exige novo token. Não há login por formulário,
redirecionamento para login, cadastro ou endpoint para emitir senhas.

Exemplo em PowerShell 7, somente para localhost HTTP:

```powershell
$base = 'http://localhost:8080'
$credential = Get-Credential -UserName $env:APP_OPERATOR_USERNAME
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$auth = @{
    Authentication = 'Basic'
    Credential = $credential
    WebSession = $session
    AllowUnencryptedAuthentication = $true # Somente localhost; use HTTPS fora dele.
}
$csrf = Invoke-RestMethod -Uri "$base/api/csrf" @auth
$auth.Headers = @{ $csrf.headerName = $csrf.token }
$body = @{ content = 'Logs conferidos.' } | ConvertTo-Json
# $code deve ser um código de incidente retornado pela criação.
Invoke-RestMethod -Method Post -Uri "$base/api/incidents/$code/notes" @auth `
    -ContentType 'application/json; charset=utf-8' -Body $body
```

O contrato `/openapi.json` é público e descreve Basic e CSRF. Erros 401 e 403 usam
o mesmo formato JSON dos demais erros tratados. 401 inclui `WWW-Authenticate`;
403 pode indicar falta de permissão ou CSRF ausente/inválido. A proteção CSRF roda
antes da autenticação de escritas: um POST anônimo sem token pode retornar 403.
Mensagens não revelam se o usuário existe. Não envie credenciais ao importar o
contrato em serviços de terceiros.

## Permissões

| Conta | Consultar incidentes/notas/histórico | Criar incidente/nota e alterar status |
| --- | --- | --- |
| VIEWER | Sim | Não (403, inclusive com CSRF válido) |
| OPERATOR | Sim | Sim, com CSRF válido |

Ambas obtêm tokens em GET /api/csrf. Os perfis são definidos no servidor e não
podem ser enviados em cabeçalhos do cliente. Caminhos e métodos não listados são
negados por padrão. HEAD é permitido nas consultas de incidentes. A autorização
é aplicada na fronteira HTTP; não há tarefas internas expostas ao cliente.

Esta etapa configura duas contas por ambiente. Contas individuais,
gestão de usuários e limitação de tentativas seguem no roadmap.
Os testes de HTTP usam a cadeia real de filtros, BCrypt e tokens de sessão reais;
conferem 401/403 e verificam que gravações negadas não alteram o banco isolado.

## Consultar a identidade atual

`GET /api/me` autenticado retorna somente `username` e `roles`, por exemplo
`{"username":"andre","roles":["OPERATOR"]}`. VIEWER e OPERATOR podem consultar a
própria identidade. A resposta não lista contas nem inclui senhas/hashes e envia
Cache-Control para impedir armazenamento. Cookie de sessão sem credenciais segue
retornando 401. Perfis ou nomes enviados em outros cabeçalhos não mudam a conta.
O endpoint é somente leitura e não exige CSRF para GET.

Após preparar `$auth` no exemplo acima:

```powershell
Invoke-RestMethod -Uri "$base/api/me" @auth
```

## Autoria de notas

Cada nova nota registra `author` com o nome da conta autenticada no momento da
criação. Não envie esse campo no corpo: ele é somente de saída. Um valor `author`
extra ou cabeçalho de identidade enviado pelo cliente não altera a autoria.
A coluna não é editável pela API; trocar o nome da conta na configuração não
reescreve notas anteriores. Notas existentes antes da migration V5 retornam
`author: null`, pois não há evidência do autor original.

A autoria identifica a conta configurada, não garante a identidade de uma pessoa
se credenciais forem compartilhadas. A versão atual mantém duas contas por
ambiente; não há cadastro, exclusão ou edição de usuários pela API.
