// Prueba de carga de Sendero Seguro con k6 (solo lecturas; no crea datos).
// Escenarios: uso normal (20 usuarios), pico (hasta 100 usuarios) e inicio de sesión en ráfaga.
//
//   k6 run -e BASE=https://<servidor> -e ESCENARIO=normal|pico|login pruebas-carga/carga-k6.js
//
// Usa la cuenta de demostración usuario@sendero.com. El resumen se guarda en SALIDA (por defecto resultado-k6.json).
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend } from 'k6/metrics';

const BASE = __ENV.BASE + '/api/v1';
const ESCENARIO = __ENV.ESCENARIO || 'normal';
const tLogin = new Trend('t_login', true);

const escenarios = {
  normal: { executor: 'ramping-vus', startVUs: 0, stages: [
    { duration: '30s', target: 20 }, { duration: '2m', target: 20 }, { duration: '20s', target: 0 }] },
  pico: { executor: 'ramping-vus', startVUs: 0, stages: [
    { duration: '30s', target: 25 }, { duration: '30s', target: 50 }, { duration: '30s', target: 75 },
    { duration: '1m', target: 100 }, { duration: '20s', target: 0 }] },
  login: { executor: 'constant-vus', vus: 10, duration: '1m' },
};

export const options = {
  scenarios: { [ESCENARIO]: escenarios[ESCENARIO] },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ESCENARIO === 'login' ? ['p(95)<3000'] : ['p(95)<1000'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  const r = http.post(`${BASE}/auth/login`, JSON.stringify({ usuario: 'usuario@sendero.com', contrasena: 'usuario123' }),
    { headers: { 'Content-Type': 'application/json' } });
  return { token: r.json('token') };
}

export default function (datos) {
  if (ESCENARIO === 'login') {
    const r = http.post(`${BASE}/auth/login`, JSON.stringify({ usuario: 'usuario@sendero.com', contrasena: 'usuario123' }),
      { headers: { 'Content-Type': 'application/json' }, tags: { nombre: 'login' } });
    tLogin.add(r.timings.duration);
    check(r, { 'login 200': (x) => x.status === 200 });
    sleep(1);
    return;
  }
  const h = { headers: { Authorization: `Bearer ${datos.token}` } };
  const rutas = ['/feed', '/mapa-calor', '/mapas/version', '/contactos', '/usuarios/me', '/mapas/riesgo/pronostico', '/catalogo'];
  for (const ruta of rutas) {
    const r = http.get(BASE + ruta, Object.assign({ tags: { nombre: ruta } }, h));
    check(r, { 'estado 200': (x) => x.status === 200 });
    sleep(ESCENARIO === 'pico' ? 0.3 : 1 + Math.random());
  }
}

export function handleSummary(data) {
  return { [__ENV.SALIDA || 'resultado-k6.json']: JSON.stringify(data) };
}
