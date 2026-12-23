# Executar com Docker Compose

Requer Docker Engine/Desktop com Compose v2 e acesso às imagens Temurin 21 e
PostgreSQL 18.7 e ao Maven Central. Configure no ambiente `DB_PASSWORD`,
`APP_OPERATOR_USERNAME`, `APP_OPERATOR_PASSWORD_HASH`, `APP_VIEWER_USERNAME` e
`APP_VIEWER_PASSWORD_HASH`, conforme o README e SECURITY.md. Não versione senhas
ou hashes. Valores definidos no ambiente são passados diretamente; não grave hashes
com `$` sem aspas em arquivos de interpolação.

```powershell
docker compose up --build --wait
Invoke-RestMethod http://localhost:8080/actuator/health
docker compose down
```

`APP_PORT` pode mudar a porta local. A API só é publicada em 127.0.0.1; o banco
não publica porta no host. O volume `postgres_data` preserva dados entre reinícios.
`down` preserva o volume; `down --volumes` apaga os dados e não deve ser usado para
parar um ambiente com dados que precisam ser mantidos. Senhas de um volume existente
não são alteradas apenas por mudar variáveis: faça a rotação no banco separadamente.

A imagem é construída com Maven wrapper em Java 21 e executa com JRE 21 como UID
10001. O build da imagem pula os testes por não ter banco disponível; o CI executa
`verify` completo com PostgreSQL isolado antes do teste de contêiner. Não há senha
embutida na imagem. As tags são explícitas, mas não fixadas por digest.

O healthcheck consulta /actuator/health. O status agregado inclui o banco e retorna
503 quando indisponível, sem detalhes internos. O CI sobe um projeto Compose único
com volume descartável, verifica UID, autenticação, parada/retorno do banco e remove
somente esse projeto ao terminar. Não usa o banco de desenvolvimento.

A configuração é para execução local reproduzível; HTTPS, backup/restauração,
limites de recursos e configuração de proxy devem ser definidos para implantação.
O período de parada do contêiner é 30s, maior que a fase graciosa da aplicação (20s).

## Backup lógico e ensaio de restauração

Com Python 3 e o Compose em execução, usando as mesmas variáveis de ambiente:

```powershell
New-Item -ItemType Directory -Force backups
python scripts/database_backup.py backup backups/incidenthub-20261223.dump
python scripts/database_backup.py restore backups/incidenthub-20261223.dump restore_ensaio
```

Use um nome de arquivo novo a cada execução. O script usa pg_dump -Fc do próprio
PostgreSQL 18.7 e publica o arquivo completo sem sobrescrever arquivos existentes.
A publicação usa hard link no mesmo filesystem; se não for suportado, falha sem
substituir o destino. O diretório deve existir. `--project NOME` antes da ação
seleciona um projeto Compose explícito.

A restauração valida o catálogo do arquivo e cria obrigatoriamente um banco novo
com prefixo restore_. Se já existir, recusa. Não executa clean/drop e nunca altera
o banco incidenthub. Em falha, o banco novo é mantido para inspeção; escolha outro
nome após investigar. Não repointe a aplicação automaticamente para o ensaio.

Arquivos contêm dados sensíveis sem criptografia; proteja acesso e mantenha cópia
fora da máquina. No POSIX são criados com modo 0600; no Windows configure ACLs.
Restaure somente arquivos de origem confiável. Roles/globais, credenciais externas,
WAL/PITR, retenção e cópias externas não fazem parte deste backup lógico.

O CI restaura em banco novo e compara incidentes, notas com autor/legado, histórico,
migrations e sequência. Também testa recusa de sobrescrita e preservação da origem.

## Limites de recursos

O Compose aplica limites locais de memória, CPU e processos (sem depender de Swarm):

| Serviço | Memória | CPU | Processos/threads | Memória + swap |
| --- | --- | --- | --- | --- |
| app | 1 GiB | 1,5 | 256 | 1 GiB |
| db | 512 MiB | 1 | 128 | 512 MiB |

Swap adicional fica desabilitado quando o host suporta esse controle. A JVM usa
até 75% da memória disponível para heap; o restante precisa acomodar memória nativa,
threads e o healthcheck. Esses valores são iniciais para demonstração local, sem
teste de carga. Ajuste o Compose conforme medições antes de implantar. O CI inspeciona
os limites efetivos via Docker e roda os testes operacionais dentro deles.
