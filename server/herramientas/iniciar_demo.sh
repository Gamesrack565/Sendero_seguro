#!/bin/sh
# Lo ejecuta el servicio «demo» de docker-compose.yml una vez que el servidor está listo:
#  1. siembra las cuentas y el historial de demostración (solo si todavía no existen);
#  2. pide al servidor generar el mapa de calor y el pronóstico IA-2 con esos reportes.
set -e

if [ "$(psql "$URL_BD" -tAc "SELECT count(*) FROM usuario WHERE correo = 'admin@sendero.com'")" = "0" ]; then
  python3 sembrar_demo.py | psql "$URL_BD" -v ON_ERROR_STOP=1 -q
  echo "Datos de demostración sembrados."
else
  echo "Los datos de demostración ya existen; no se vuelven a sembrar."
fi

TOKEN=$(curl -fs -X POST "$URL_API/auth/login" -H 'Content-Type: application/json' \
  -d '{"usuario":"admin@sendero.com","contrasena":"admin123"}' | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
curl -fs -X POST "$URL_API/mapa-calor/generar" -H "Authorization: Bearer $TOKEN" > /dev/null
echo "Mapa de calor y pronóstico IA-2 generados. Consola lista en http://localhost:${PUERTO_WEB:-8080}"
