const trafficPanel = document.querySelector('[data-trip-traffic]');

if (trafficPanel) {
    const map = trafficPanel.closest('figure');
    const layer = map.querySelector('[data-traffic-markers]');
    const button = trafficPanel.querySelector('[data-traffic-toggle]');
    const status = trafficPanel.querySelector('[data-traffic-status]');
    const {world, left, top} = Object.fromEntries(Object.entries(layer.dataset).map(([key, value]) => [key, Number(value)]));
    const samples = JSON.parse(map.querySelector('[data-trip-replay]').dataset.samples);
    const svg = layer.ownerSVGElement;
    const {width, height} = svg.viewBox.baseVal;
    const svgNS = 'http://www.w3.org/2000/svg';
    const limit = 2000;
    let loaded = false;
    let summary = '';

    function project(lat, lon) {
        let x = (lon + 180) / 360 * world;
        x += Math.round((left + width / 2 - x) / world) * world;
        const r = Math.max(-85.05112878, Math.min(85.05112878, lat)) * Math.PI / 180;
        const y = (1 - Math.asinh(Math.tan(r)) / Math.PI) / 2 * world;
        return [x - left, y - top];
    }

    const route = samples.map(({lat, lon}) => project(lat, lon));

    function coverage() {
        const cells = new Map();
        const size = 0.1;
        for (let i = 0; i < samples.length; i++) {
            const a = samples[Math.max(0, i - 1)];
            const b = samples[i];
            const delta = ((b.lon - a.lon + 540) % 360) - 180;
            const steps = Math.max(1, Math.ceil(Math.max(Math.abs(b.lat - a.lat), Math.abs(delta)) / (size / 4)));
            for (let j = 0; j <= steps; j++) {
                const lon = ((a.lon + delta * j / steps + 540) % 360) - 180;
                const row = Math.floor((a.lat + (b.lat - a.lat) * j / steps) / size);
                const column = Math.floor(lon / size);
                const bounds = [Math.max(-90, row * size - .002), Math.max(-180, column * size - .002),
                    Math.min(90, (row + 1) * size + .002), Math.min(180, (column + 1) * size + .002)];
                cells.set(`${row}:${column}`, bounds.map(n => n.toFixed(3)).join(','));
                if (cells.size > 40) throw new Error('This trip covers too large an area for the traffic-sign layer.');
            }
        }
        return [...cells.values()];
    }

    function nearRoute(x, y, latitude) {
        const radius = 70 * world / (40_075_017 * Math.max(.087, Math.cos(latitude * Math.PI / 180)));
        if (x < 0 || y < 0 || x > width || y > height) return false;
        for (let index = 1; index < route.length; index++) {
            const [a, b] = route[index - 1], [c, d] = route[index];
            if (x < Math.min(a, c) - radius || x > Math.max(a, c) + radius ||
                y < Math.min(b, d) - radius || y > Math.max(b, d) + radius) continue;
            const dx = c - a, dy = d - b;
            const projection = dx || dy ? Math.max(0, Math.min(1, ((x - a) * dx + (y - b) * dy) / (dx * dx + dy * dy))) : 0;
            if ((x - a - projection * dx) ** 2 + (y - b - projection * dy) ** 2 <= radius ** 2) return true;
        }
        return false;
    }

    function element(tag, attrs) {
        const node = document.createElementNS(svgNS, tag);
        for (const [name, value] of Object.entries(attrs)) node.setAttribute(name, value);
        return node;
    }

    function marker(node, x, y) {
        const sign = node.tags.highway === 'stop';
        const label = sign ? 'Stop sign' : 'Traffic light';
        const group = element('g', {transform: `translate(${x} ${y})`, 'aria-label': label, role: 'img'});
        const title = element('title', {});
        title.textContent = label;
        group.append(title);
        if (sign) {
            group.append(element('path', {d:'M-3 -7H3L7 -3V3L3 7H-3L-7 3V-3Z',fill:'#ba172a',stroke:'#fff','stroke-width':1.3}),
                element('path', {d:'M-3 0H3',stroke:'#fff','stroke-width':1.5,'stroke-linecap':'round'}));
        } else {
            group.append(element('rect', {x:-4,y:-8,width:8,height:16,rx:2,fill:'#171717',stroke:'#fff','stroke-width':1.2}));
            for (const [cy, fill] of [[-4,'#ff5264'],[0,'#ffc64f'],[4,'#57d685']]) {
                group.append(element('circle', {cx:0,cy,r:1.4,fill}));
            }
        }
        return group;
    }

    button.addEventListener('click', async () => {
        const show = button.getAttribute('aria-pressed') !== 'true';
        button.setAttribute('aria-pressed', String(show));
        layer.toggleAttribute('hidden', !show);
        button.textContent = show ? 'Hide traffic lights and stop signs' : 'Show traffic lights and stop signs';
        if (!show || loaded) {
            status.textContent = show ? summary : 'Current map data from OpenStreetMap';
            return;
        }
        button.disabled = true;
        status.textContent = 'Loading mapped traffic lights and stop signs…';
        try {
            const query = coverage().map(box => `node["highway"~"^(traffic_signals|stop)$"](${box});`).join('');
            const url = new URL('https://overpass.private.coffee/api/interpreter');
            url.searchParams.set('data', `[out:json][timeout:12];(${query});out ${limit};`);
            const response = await fetch(url,{credentials:'omit',signal:AbortSignal.timeout(15_000)});
            if (!response.ok) throw new Error();
            const body = await response.json();
            if (!Array.isArray(body.elements) || body.remark) throw new Error();
            const nodes = document.createDocumentFragment();
            let count = 0;
            for (const node of body.elements) {
                if (!['traffic_signals','stop'].includes(node.tags?.highway) || !Number.isFinite(node.lat) || !Number.isFinite(node.lon)) continue;
                const [x,y] = project(node.lat,node.lon);
                if (!nearRoute(x,y,node.lat)) continue;
                nodes.append(marker(node,x,y));
                count++;
            }
            layer.replaceChildren(nodes);
            summary = count ? `${count} mapped traffic lights and stop signs near this route.` : 'No mapped traffic lights or stop signs found near this route.';
            if (body.elements.length >= limit) summary += ' Some markers may be missing.';
            status.textContent = summary;
            loaded = true;
        } catch (error) {
            status.textContent = error.message.startsWith('This trip') ? error.message : 'Traffic markers are unavailable. Try again in a moment.';
            button.setAttribute('aria-pressed','false');
            button.textContent = 'Show traffic lights and stop signs';
        } finally {
            button.disabled = false;
        }
    });
}
