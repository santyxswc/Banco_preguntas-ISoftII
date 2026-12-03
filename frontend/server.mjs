// Servidor estático mínimo para el frontend (solo módulos nativos de Node, sin npm install).
// Uso: node server.mjs            -> http://localhost:5173
//      PORT=3000 node server.mjs  -> otro puerto
//      API_BASE=http://localhost:8088/api/v1 node server.mjs  -> gateway en otra URL (sin tocar public/config.js)
//      HOST=0.0.0.0 node server.mjs -> acepta conexiones de otros equipos (por defecto solo del propio)
import { createServer } from 'node:http';
import { readFileSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import { extname, join, normalize, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(fileURLToPath(new URL('./public', import.meta.url)));
const PORT = Number(process.env.PORT || 5173);
// Por defecto solo escucha en la interfaz local; la imagen Docker define HOST=0.0.0.0
const HOST = process.env.HOST || '127.0.0.1';
const TYPES = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'text/javascript; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.svg': 'image/svg+xml',
    '.ico': 'image/x-icon',
};
const TEXTO = 'text/plain; charset=utf-8';

// Con API_BASE definido, /config.js se genera desde el entorno: la misma imagen Docker sirve
// para cualquier URL del gateway. Sin la variable se entrega public/config.js tal cual.
const API_BASE = process.env.API_BASE;
const RUNTIME_CONFIG = API_BASE && `window.APP_CONFIG = ${JSON.stringify({
    API_BASE,
    SWAGGER_URL: process.env.SWAGGER_URL || API_BASE.replace(/\/api\/v1\/?$/, '') + '/swagger-ui.html',
    AUTH_CLIENT_ID: process.env.AUTH_CLIENT_ID || 'banco-preguntas-frontend',
})};\n`;

// Origen del API Gateway (esquema://host:puerto): el único destino externo que la política de
// seguridad de contenido deja alcanzar con fetch. Sale de API_BASE o, si no está, de public/config.js.
function origenDelGateway() {
    let base = API_BASE;
    if (!base) {
        try {
            base = /API_BASE:\s*['"]([^'"]+)['"]/.exec(readFileSync(join(ROOT, 'config.js'), 'utf8'))?.[1];
        } catch { /* sin config.js solo se permite el propio origen */ }
    }
    try {
        const url = new URL(base);
        return url.protocol === 'http:' || url.protocol === 'https:' ? url.origin : null;
    } catch {
        return null; // URL relativa o inválida: basta con 'self'
    }
}

// Cabeceras de seguridad de todas las respuestas. La aplicación no usa scripts ni estilos en línea,
// así que la política no necesita 'unsafe-inline' ni 'unsafe-eval'.
const SECURITY_HEADERS = {
    'Content-Security-Policy': [
        "default-src 'none'",
        "script-src 'self'",
        "style-src 'self'",
        "img-src 'self' data:",
        "font-src 'self'",
        ["connect-src 'self'", origenDelGateway()].filter(Boolean).join(' '),
        "form-action 'self'",
        "base-uri 'none'",
        "frame-ancestors 'none'",
    ].join('; '),
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'no-referrer',
    'Permissions-Policy': 'accelerometer=(), camera=(), geolocation=(), gyroscope=(), magnetometer=(), microphone=(), payment=(), usb=()',
    'Cross-Origin-Opener-Policy': 'same-origin',
    'Cross-Origin-Resource-Policy': 'same-origin',
};

function responder(req, res, status, headers, body) {
    res.writeHead(status, { ...SECURITY_HEADERS, ...headers });
    res.end(req.method === 'HEAD' ? undefined : body);
}

async function atender(req, res) {
    if (req.method !== 'GET' && req.method !== 'HEAD') {
        responder(req, res, 405, { 'Content-Type': TEXTO, Allow: 'GET, HEAD' }, 'Método no permitido');
        return;
    }
    let path;
    try {
        path = decodeURIComponent(new URL(req.url, 'http://localhost').pathname);
    } catch {
        // Secuencia % mal formada (p. ej. GET /%): es un error del cliente, no del servidor
        responder(req, res, 400, { 'Content-Type': TEXTO }, 'Solicitud incorrecta');
        return;
    }
    if (path.includes('\0')) {
        responder(req, res, 400, { 'Content-Type': TEXTO }, 'Solicitud incorrecta');
        return;
    }
    if (RUNTIME_CONFIG && path === '/config.js') {
        responder(req, res, 200, { 'Content-Type': TYPES['.js'], 'Cache-Control': 'no-store' }, RUNTIME_CONFIG);
        return;
    }
    // Solo se sirve lo que está dentro de public/. Se compara con el separador para que un
    // directorio hermano con el mismo prefijo (public-x) no pase la comprobación.
    const file = normalize(join(ROOT, path === '/' ? 'index.html' : path));
    if (file !== ROOT && !file.startsWith(ROOT + sep)) {
        responder(req, res, 403, { 'Content-Type': TEXTO }, 'Prohibido');
        return;
    }
    let body;
    let type;
    try {
        body = await readFile(file);
        type = TYPES[extname(file)] || 'application/octet-stream';
    } catch {
        // SPA: cualquier ruta desconocida devuelve la aplicación
        body = await readFile(join(ROOT, 'index.html'));
        type = TYPES['.html'];
    }
    responder(req, res, 200, { 'Content-Type': type }, body);
}

const server = createServer((req, res) => {
    // Ninguna excepción de una petición puede terminar el proceso: se responde 500 y se sigue atendiendo
    atender(req, res).catch((error) => {
        console.error('Error al atender la petición:', error);
        if (res.headersSent) {
            res.destroy();
        } else {
            responder(req, res, 500, { 'Content-Type': TEXTO }, 'Error interno');
        }
    });
});

server.listen(PORT, HOST, () => {
    console.log(`Frontend Banco de Preguntas en http://localhost:${server.address().port}`);
    console.log('Consume la API REST del API Gateway configurada en public/config.js');
});

// Parada ordenada: como proceso principal del contenedor, Node no termina con SIGTERM si no se atiende
for (const signal of ['SIGTERM', 'SIGINT']) {
    process.on(signal, () => {
        server.close(() => process.exit(0));
        server.closeAllConnections();
    });
}
