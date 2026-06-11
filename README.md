# 🍽️ Restaurante — Microservicios con Docker

Arquitectura de tres microservicios para el sistema de gestión de platillos de un restaurante.

## Estructura del proyecto

```
restaurante/
├── backend/                # Servicio Java REST
│   ├── ServidorRest.java
│   └── Dockerfile
├── frontend/               # Dashboard HTML/JS
│   ├── index.html
│   └── Dockerfile
├── gateway/                # API Gateway (Nginx)
│   ├── nginx.conf
│   └── Dockerfile
├── docker-compose.yml
└── README.md
```

## Microservicios

| Servicio   | Tecnología       | Puerto interno | Descripción                        |
|------------|------------------|----------------|------------------------------------|
| `backend`  | Java 21 + JDK    | 8080           | Lógica del restaurante (REST API)  |
| `frontend` | Nginx + HTML     | 3000           | Dashboard de monitoreo             |
| `gateway`  | Nginx            | **80** (público) | Proxy reverso / punto de entrada |

El único puerto expuesto al host es el **80** del gateway. Backend y frontend son internos.

## Endpoints API (vía gateway en `localhost:80`)

| Método   | Ruta                        | Descripción                     |
|----------|-----------------------------|---------------------------------|
| `POST`   | `/platillos`                | Agregar platillo al mostrador   |
| `GET`    | `/platillos?tipo=<tipo>`    | Tomar platillo (caliente/frio/rapido) |
| `GET`    | `/mostrador`                | Estado actual de las colas      |
| `GET`    | `/estadisticas`             | Estadísticas del sistema        |
| `DELETE` | `/restaurante`              | Cerrar el restaurante           |

## Requisitos

- [Docker](https://docs.docker.com/get-docker/) >= 20.10
- [Docker Compose](https://docs.docker.com/compose/) >= 2.0

## Despliegue rápido

```bash
# 1. Clonar / posicionarse en la carpeta del proyecto
cd restaurante

# 2. Construir imágenes y levantar todos los servicios
docker compose up --build

# 3. Abrir el dashboard
open http://localhost        # macOS
xdg-open http://localhost    # Linux
# o simplemente visita http://localhost en el navegador
```

Para ejecutar en segundo plano:

```bash
docker compose up --build -d
```

## Comandos útiles

```bash
# Ver logs de todos los servicios
docker compose logs -f

# Ver logs solo del backend
docker compose logs -f backend

# Detener y eliminar contenedores
docker compose down

# Detener y eliminar también las imágenes construidas
docker compose down --rmi local
```

## Ejemplo de petición manual (curl)

```bash
# Agregar un platillo
curl -X POST http://localhost/platillos \
  -H "Content-Type: application/json" \
  -d '{"nombre":"Tacos","prioridad":1,"tipo":"rapido"}'

# Tomar un platillo
curl http://localhost/platillos?tipo=rapido

# Estado del mostrador
curl http://localhost/mostrador

# Estadísticas
curl http://localhost/estadisticas
```
