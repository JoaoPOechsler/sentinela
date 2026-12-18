#!/bin/bash
# Roda uma vez, na primeira partida do MySQL (volume vazio): cria um banco para cada
# serviço e dá ao usuário das aplicações acesso só a eles.
set -euo pipefail

mysql --protocol=socket -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE DATABASE IF NOT EXISTS central CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS alertas CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
GRANT ALL PRIVILEGES ON central.* TO '${MYSQL_USER}'@'%';
GRANT ALL PRIVILEGES ON alertas.* TO '${MYSQL_USER}'@'%';
FLUSH PRIVILEGES;
SQL
echo "Bancos central e alertas criados para o usuário ${MYSQL_USER}"
