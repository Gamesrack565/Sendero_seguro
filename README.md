<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="web/public/alcor-logo-blanco.png">
  <img src="web/public/alcor-logo.png" alt="Sendero Seguro" width="170">
</picture>

# Sendero Seguro

**Sistema de alertas de emergencia y seguridad comunitaria para la comunidad del IPN**

App Android · Servidor en la nube · Consola web para operadores · Inteligencia artificial

[![Release](https://img.shields.io/github/v/release/Gamesrack565/Sendero_seguro?label=APK&color=8b2c4a)](https://github.com/Gamesrack565/Sendero_seguro/releases/latest) ![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white) ![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white) ![Ktor](https://img.shields.io/badge/Ktor-3.6-087CFA?logo=ktor&logoColor=white) ![React](https://img.shields.io/badge/React-18-61DAFB?logo=react&logoColor=black) ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white) ![Azure](https://img.shields.io/badge/Azure-App%20Service-0078D4?logo=microsoftazure&logoColor=white) ![Docker](https://img.shields.io/badge/Docker-listo-2496ED?logo=docker&logoColor=white)

[**Consola web**](https://sendero-seguro-bse3efh5ddexczcx.mexicocentral-01.azurewebsites.net) · [**Descargar la app**](https://gamesrack565.github.io/Sendero_seguro/) · [**Inicio rápido con Docker**](#-inicio-rápido-con-docker) · [**Documentación**](#-documentación)

</div>

---

## 📍 ¿Qué es?

Sendero Seguro permite a cualquier integrante de la comunidad politécnica **pedir ayuda con un solo toque**. La alerta llega al servidor por internet, por una **red de malla Bluetooth** entre teléfonos cercanos o por **SMS**, así que funciona incluso sin datos. El servidor la **asigna a la unidad de seguridad más cercana**, avisa a la **red de apoyo** de la persona con un enlace de ubicación en vivo y registra cada paso en una bitácora encadenada.

La comunidad también puede **reportar incidentes**, consultar el **mapa de calor** y el **pronóstico de riesgo por zona** calculado con IA, y trazar una **ruta segura** para caminar.

<div align="center">
  <img src="docs/img/app.png" alt="App Android: pedir ayuda, alerta en atención, pronóstico de riesgo y reportes" width="100%">
  <sub>App Android: botón de pánico, alerta en atención, pronóstico de riesgo IA-2 y reportes de la comunidad</sub>
</div>

## 🌐 Sistema desplegado

| | Dirección |
|---|---|
| 🖥️ **Consola web** (operadores y administradores) | https://sendero-seguro-bse3efh5ddexczcx.mexicocentral-01.azurewebsites.net |
| 📱 **Página de descarga de la app** | https://gamesrack565.github.io/Sendero_seguro/ |
| 📦 **APK más reciente** | [Releases de GitHub](https://github.com/Gamesrack565/Sendero_seguro/releases/latest) |
| 🔌 **API REST** | `https://sendero-seguro-bse3efh5ddexczcx.mexicocentral-01.azurewebsites.net/api/v1` · [contrato OpenAPI](docs/api/openapi.yaml) |

### Cuentas de demostración

Los datos de demostración (cuentas, unidades y 60 días de historial alrededor de ESCOM) son los mismos en Azure y en Docker. La cuenta de administrador se entrega por separado.

| Rol | Usuario | Contraseña | Dónde entra |
|---|---|---|---|
| 🚓 Operador · Caseta ESCOM | `operador@sendero.com` | `operador123` | Consola web y app |
| 🙋 Integrante · Sofía Ramírez | `usuario@sendero.com` | `usuario123` | App |
| 👥 Coordinador de círculo | `coordinador@sendero.com` | `coordinador123` | App |

> [!NOTE]
> Los teléfonos de la demostración (55 0000 0xxx) son ficticios: el servidor nunca les manda SMS reales. Al entrar en un teléfono nuevo, la app pide crear un PIN de cancelación de 4 dígitos.

## ✨ Funciones principales

<table>
<tr>
<td width="50%" valign="top">

### 📱 App Android
- **Botón de pánico** con cuenta regresiva y cancelación con PIN; un PIN incorrecto se marca como **posible coacción**.
- **Cuatro canales de envío**: internet, malla Bluetooth (BLE), SMS y cola sin conexión.
- **Ubicación en vivo** mientras la alerta está activa.
- **Red de apoyo**: contactos de confianza y círculos (grupo, salón, familia).
- **Reportes comunitarios** con fotos o audio, también anónimos.
- **Mapa de calor**, **pronóstico de riesgo IA-2** y **ruta segura** sin conexión.

</td>
<td width="50%" valign="top">

### 🖥️ Consola web (PWA)
- **Operador**: cola de alertas ordenada por **prioridad IA-4**, acuse, atención y cierre en tiempo real.
- **Tablero** con indicadores del turno.
- **Administrador**: usuarios, unidades, catálogo de incidentes, **moderación asistida por IA-3**, estadísticas con exportación a PDF y CSV, bitácora y modelos de IA.
- Se instala como app en el teléfono o la computadora.

</td>
</tr>
<tr>
<td valign="top">

### ☁️ Servidor
- **API REST + WebSocket** para la consola y el enlace de ubicación.
- **Asignación automática** a la unidad más cercana y escalamiento.
- **Avisos** por push (Firebase) y SMS con reintentos.
- **Bitácora encadenada** (no se puede alterar sin que se note).
- Contraseñas con **Argon2id**, sesiones JWT y bloqueo por intentos.

</td>
<td valign="top">

### 🧠 Inteligencia artificial
| Modelo | Qué hace |
|---|---|
| **IA-1** | Clasifica el tipo de incidente a partir del relato |
| **IA-2** | Pronostica el riesgo por zona y franja horaria |
| **IA-3** | Detecta reportes duplicados, datos personales y spam |
| **IA-4** | Calcula la urgencia de cada alerta (0 a 100) |

Se entrenan en Python ([`ia/`](ia)) y corren en Kotlin en el servidor; IA-1 también en el teléfono, sin internet.

</td>
</tr>
</table>

<div align="center">
  <img src="docs/img/consola-alertas.png" alt="Consola web del operador" width="49%">
  <img src="docs/img/consola-moderacion.png" alt="Moderación de reportes en la consola" width="49%">
  <br><sub>Consola web: alertas del operador con mapa de riesgo y moderación asistida por IA-3</sub>
</div>

## 🏗️ Arquitectura

```mermaid
flowchart LR
    subgraph Telefono["📱 App Android"]
        A[Botón de pánico<br/>reportes · mapas]
    end
    subgraph Malla["Teléfonos cercanos"]
        B[Malla BLE]
    end
    subgraph Azure["☁️ Microsoft Azure"]
        S["Servidor Ktor<br/>API REST · WebSocket<br/>IA-1 a IA-4"]
        C["Consola web (PWA)<br/>servida por el mismo servidor"]
        D[("PostgreSQL 16")]
        F[("Blob Storage<br/>fotos · audios · mapas")]
    end
    O["🖥️ Operador / Administrador"]
    R["👥 Red de apoyo"]

    A -- internet --> S
    A -- Bluetooth --> B -- internet --> S
    A -- SMS --> G[Celular pasarela] --> S
    S --- D
    S --- F
    C --- S
    O --> C
    S -- push · SMS · enlace en vivo --> R
```

| Capa | Tecnologías |
|---|---|
| **App Android** | Kotlin 2.2, Jetpack Compose, Room, WorkManager, Retrofit, MapLibre, Bluetooth LE |
| **Servidor** | Kotlin, Ktor 3.6 (Netty), PostgreSQL 16, Flyway, HikariCP, Argon2id, JWT, PDFBox |
| **Consola web** | React 18, TypeScript, Vite, Leaflet, PWA (Workbox) |
| **IA** | Python (scikit-learn y NumPy) para entrenar; inferencia en Kotlin desde modelos exportados a JSON |
| **Nube** | Azure App Service B1 (Java 21), Azure Database for PostgreSQL, Azure Blob Storage, Azure Monitor |
| **Avisos** | Firebase Cloud Messaging y SMS Gateway for Android |

## 🐳 Inicio rápido con Docker

Solo necesitas [Docker Desktop](https://www.docker.com/products/docker-desktop/). No hace falta instalar Java, Node ni PostgreSQL.

```bash
git clone https://github.com/Gamesrack565/Sendero_seguro.git
cd Sendero_seguro
docker compose up --build
```

La primera vez tarda unos minutos en compilar. Al terminar verás:

```text
demo-1  | Datos de demostración sembrados.
demo-1  | Mapa de calor y pronóstico IA-2 generados. Consola lista en http://localhost:8080
```

Abre **http://localhost:8080** y entra con cualquiera de las [cuentas de demostración](#cuentas-de-demostración).

| Servicio | Qué hace |
|---|---|
| `postgres` | Base de datos PostgreSQL 16 (puerto 5432) |
| `servidor` | API y consola web en http://localhost:8080; crea las tablas al arrancar |
| `demo` | Se ejecuta una vez: siembra las cuentas y el historial, y genera el mapa de calor y el pronóstico |

<details>
<summary><b>Más comandos de Docker</b></summary>

```bash
docker compose up -d --build      # en segundo plano
docker compose logs -f servidor   # ver el registro del servidor
docker compose down               # detener (los datos se conservan)
docker compose down -v            # detener y borrar todos los datos
PUERTO_WEB=9090 docker compose up # usar otro puerto
```

Para publicar el sistema fuera de tu computadora, copia [`.env.ejemplo`](.env.ejemplo) como `.env` y define llaves propias de 32 caracteres o más.

</details>

## 🛠️ Desarrollo sin Docker

<details>
<summary><b>Servidor y consola web</b></summary>

Requisitos: JDK 21, Node 20 o superior y Docker (solo para la base de datos).

```bash
docker compose up -d postgres            # base de datos local
./gradlew :server:run                    # API en http://localhost:8080 con datos de prueba
cd web && npm install && npm run dev     # consola con recarga en vivo en http://localhost:5173
./gradlew :server:buildFatJar            # jar único con la consola incluida (el que se despliega)
```

El servidor se configura en [`server/src/main/resources/application.conf`](server/src/main/resources/application.conf); cada valor se puede reemplazar con una variable de entorno.

</details>

<details>
<summary><b>App Android</b></summary>

Requisitos: Android Studio con el SDK de Android 37.

```bash
./gradlew :app:installDebug              # versión de depuración contra el servidor local (10.0.2.2:8080)
./gradlew :app:assembleRelease           # APK firmada contra Azure
```

En un teléfono físico, la versión de depuración usa la dirección de `senderoApiUrl` en `local.properties`. La firma de la release se lee de `local.properties` (`senderoFirmaArchivo`, `senderoFirmaAlias`, `senderoFirmaClave`); la llave nunca se sube al repositorio.

</details>

## ✅ Pruebas

| Conjunto | Comando | Resultado |
|---|---|---|
| Servidor (191 pruebas contra PostgreSQL real) | `./gradlew :server:test` | ✅ 191/191 |
| App (104 pruebas, incluye integración con el servidor) | `./gradlew :app:testDebugUnitTest` | ✅ 104/104 |
| Consola web (compilación estricta) | `cd web && npm run typecheck` | ✅ sin errores |
| Carga con k6 en Azure (20 y 100 usuarios) | `k6 run -e BASE=<url> -e ESCENARIO=normal pruebas-carga/carga-k6.js` | ✅ 0 errores en 14,053 peticiones |
| Lighthouse de la consola en Azure | — | ⚡ 100 rendimiento · ♿ 100 accesibilidad |

El detalle está en el documento de pruebas del Prototipo 4.

## 📂 Estructura del repositorio

```text
Sendero_seguro/
├── app/                 App Android (Kotlin + Jetpack Compose)
├── server/              Servidor Ktor, migraciones de PostgreSQL y modelos de IA
│   └── herramientas/    Siembra de la demostración, carga del grafo peatonal y del mapa base
├── web/                 Consola web para operadores y administradores (React + TypeScript)
├── ia/                  Entrenamiento de los modelos IA-1 a IA-4 (Python)
├── db/                  Esquema de la base de datos local del teléfono
├── docs/                Contrato de la API, guías por módulo e imágenes
├── pruebas-carga/       Pruebas de carga (k6 y Java)
├── pruebas-nube/        Scripts que recorren la API en Azure
├── Dockerfile           Imagen del servidor con la consola incluida
├── docker-compose.yml   Sistema completo: base de datos, servidor y demostración
└── index.html           Página de descarga de la app (GitHub Pages)
```

## 📚 Documentación

| Documento | Contenido |
|---|---|
| **Documentación técnica** | Arquitectura, modelo de datos, API, IA, seguridad, instalación y despliegue |
| **Manual de usuario** | Uso de la app y de la consola, paso a paso y con capturas |
| [`docs/api/openapi.yaml`](docs/api/openapi.yaml) | Contrato de la API: cada ruta con su entrada, respuestas y errores |
| [`docs/api/README.md`](docs/api/README.md) | Mensajes del WebSocket y formato del SMS de contingencia |
| [`docs/modulo4/README.md`](docs/modulo4/README.md) | Detalle del servidor: rutas, avisos, SMS, bitácora y configuración |

## 👥 Equipo

Proyecto de **Ingeniería de Software para Sistemas Inteligentes** · Escuela Superior de Cómputo, Instituto Politécnico Nacional.

| Integrantes | |
|---|---|
| Cerón Samperio Lizeth Montserrat | Mayorga García Uriel Natanael |
| Hernández Zavala Irvin Giovanni | Ruiz López Víctor Manuel |
| Higuera Pineda Angel Abraham | Sánchez Rolón Pedro |

**Profesor:** Chadwick Carreto Arellano

<div align="center">
<sub>Ciudad de México · 2026</sub>
</div>
