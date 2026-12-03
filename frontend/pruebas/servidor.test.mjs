// Pruebas del servidor estático del frontend (sin dependencias de npm).
// Uso: node --test frontend/pruebas/
//
// Arranca server.mjs en un puerto libre y comprueba las cabeceras de seguridad, que una URL mal
// formada no tumba el proceso, la protección contra salto de directorio y los métodos permitidos.
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { request } from 'node:http';
import { dirname, join } from 'node:path';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const FRONTEND = join(dirname(fileURLToPath(import.meta.url)), '..');
const GATEWAY = 'http://gateway.prueba:8088';
// Directorio hermano de public/ con el mismo prefijo: no debe ser alcanzable
const HERMANO = join(FRONTEND, `public-prueba-${process.pid}`);
const SECRETO = 'contenido-fuera-de-public';

let servidor;
let puerto;

// Petición con la ruta tal cual (fetch la normalizaría y no dejaría probar %2f ni "/%")
function pedir(path, method = 'GET') {
    return new Promise((resolve, reject) => {
        const req = request({ host: '127.0.0.1', port: puerto, path, method }, (res) => {
            let body = '';
            res.setEncoding('utf8');
            res.on('data', (chunk) => (body += chunk));
            res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, body }));
        });
        req.on('error', reject);
        req.end();
    });
}

before(async () => {
    mkdirSync(HERMANO, { recursive: true });
    writeFileSync(join(HERMANO, 'secreto.txt'), SECRETO);
    servidor = spawn(process.execPath, ['server.mjs'], {
        cwd: FRONTEND,
        env: { ...process.env, PORT: '0', HOST: '127.0.0.1', API_BASE: `${GATEWAY}/api/v1` },
        stdio: ['ignore', 'pipe', 'inherit'],
    });
    // PORT=0 deja que el sistema elija un puerto libre; el servidor lo informa al arrancar
    puerto = await new Promise((resolve, reject) => {
        let salida = '';
        servidor.stdout.on('data', (chunk) => {
            salida += chunk;
            const m = /http:\/\/localhost:(\d+)/.exec(salida);
            if (m) resolve(Number(m[1]));
        });
        servidor.on('exit', (code) => reject(new Error(`el servidor terminó al arrancar (código ${code})`)));
    });
});

after(() => {
    servidor?.kill();
    rmSync(HERMANO, { recursive: true, force: true });
});

test('la página principal lleva las cabeceras de seguridad', async () => {
    const res = await pedir('/');
    assert.equal(res.status, 200);
    assert.match(res.headers['content-type'], /text\/html/);
    assert.match(res.body, /Banco de Preguntas/);
    assert.equal(res.headers['x-content-type-options'], 'nosniff');
    assert.equal(res.headers['x-frame-options'], 'DENY');
    assert.equal(res.headers['referrer-policy'], 'no-referrer');
    assert.equal(res.headers['cross-origin-opener-policy'], 'same-origin');
    assert.match(res.headers['permissions-policy'], /camera=\(\)/);
    const csp = res.headers['content-security-policy'];
    assert.match(csp, /default-src 'none'/);
    assert.match(csp, /script-src 'self'(;|$)/);
    assert.match(csp, /style-src 'self'(;|$)/);
    assert.match(csp, /frame-ancestors 'none'/);
    assert.doesNotMatch(csp, /unsafe-inline|unsafe-eval/);
});

test('connect-src solo permite el propio origen y el gateway de API_BASE', async () => {
    const csp = (await pedir('/')).headers['content-security-policy'];
    assert.ok(csp.split('; ').includes(`connect-src 'self' ${GATEWAY}`), csp);
});

test('config.js se genera desde API_BASE y también lleva las cabeceras', async () => {
    const res = await pedir('/config.js');
    assert.equal(res.status, 200);
    assert.match(res.body, /gateway\.prueba:8088\/api\/v1/);
    assert.equal(res.headers['x-content-type-options'], 'nosniff');
    assert.ok(res.headers['content-security-policy']);
});

test('la página no tiene scripts, estilos ni manejadores en línea (compatibles con la CSP)', async () => {
    const { body } = await pedir('/');
    assert.doesNotMatch(body, /<script(?![^>]*\bsrc=)[^>]*>/i);
    assert.doesNotMatch(body, /<style\b|\sstyle=|\son[a-z]+=/i);
});

test('GET /% responde 400 y el proceso sigue vivo', async () => {
    const res = await pedir('/%');
    assert.equal(res.status, 400);
    assert.equal(res.headers['x-content-type-options'], 'nosniff');
    assert.equal(servidor.exitCode, null);
    assert.equal((await pedir('/')).status, 200);
});

test('un byte nulo en la ruta responde 400', async () => {
    assert.equal((await pedir('/index.html%00.js')).status, 400);
});

test('el salto de directorio se rechaza con 403', async () => {
    for (const path of ['/..%2fserver.mjs', '/..%2f..%2f..%2f..%2f..%2f..%2fetc%2fpasswd', '/%2e%2e%2fDockerfile']) {
        const res = await pedir(path);
        assert.equal(res.status, 403, path);
        assert.doesNotMatch(res.body, /createServer|root:|FROM node/, path);
    }
    // La forma sin codificar la normaliza el propio analizador de URL: nunca sale de public/
    const res = await pedir('/../server.mjs');
    assert.doesNotMatch(res.body, /createServer/);
});

test('un directorio hermano con el mismo prefijo que public/ no es alcanzable', async () => {
    const res = await pedir(`/..%2fpublic-prueba-${process.pid}/secreto.txt`);
    assert.equal(res.status, 403);
    assert.doesNotMatch(res.body, new RegExp(SECRETO));
});

test('solo se aceptan GET y HEAD', async () => {
    for (const method of ['POST', 'PUT', 'DELETE', 'PATCH', 'OPTIONS']) {
        const res = await pedir('/', method);
        assert.equal(res.status, 405, method);
        assert.equal(res.headers.allow, 'GET, HEAD');
        assert.equal(res.headers['x-content-type-options'], 'nosniff');
    }
    const head = await pedir('/', 'HEAD');
    assert.equal(head.status, 200);
    assert.equal(head.body, '');
});

test('una ruta desconocida devuelve la aplicación (SPA)', async () => {
    const res = await pedir('/ruta/que/no/existe');
    assert.equal(res.status, 200);
    assert.match(res.headers['content-type'], /text\/html/);
});
