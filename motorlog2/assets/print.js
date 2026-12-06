document.getElementById('printing')?.addEventListener('click', () => window.print());

const replay = document.querySelector('[data-trip-replay]');
if (replay) {
    const map = replay.closest('figure');
    const path = map.querySelector('[data-trip-path]');
    const car = map.querySelector('[data-trip-car]');
    const svg = car.ownerSVGElement;
    const button = replay.querySelector('[data-replay-button]');
    const rate = replay.querySelector('[data-replay-rate]');
    const progress = replay.querySelector('progress');
    const elapsedLabel = replay.querySelector('[data-replay-elapsed]');
    const telemetry = map.querySelector('[data-replay-telemetry]');
    const speedLabel = telemetry.querySelector('[data-replay-speed]');
    const directionLabel = telemetry.querySelector('[data-replay-direction]');
    const timeLabel = telemetry.querySelector('[data-replay-time]');
    const km = replay.dataset.unit === 'km';
    const clock = new Intl.DateTimeFormat('en-US', {timeZone: replay.dataset.timezone, timeStyle: 'medium'});
    const samplePoints = JSON.parse(replay.dataset.samples).map((sample,index) => {
        const point = path.points.getItem(index);
        return {...sample, x: point.x, y: point.y};
    });
    const points = samplePoints.filter((point,index) => point.time < (samplePoints[index+1]?.time ?? Infinity));

    if (points.length > 1) {
        const start = points[0].time;
        const duration = points.at(-1).time - start;
        const segments = points.slice(1).map((end,index) => {
            const begin = points[index];
            const latA = begin.lat * Math.PI / 180;
            const latB = end.lat * Math.PI / 180;
            const longitude = (end.lon - begin.lon) * Math.PI / 180;
            const arc = Math.sin((latB - latA) / 2) ** 2 +
                Math.cos(latA) * Math.cos(latB) * Math.sin(longitude / 2) ** 2;
            const meters = 12_742_000 * Math.asin(Math.min(1,Math.sqrt(arc)));
            const east = Math.sin(longitude) * Math.cos(latB);
            const north = Math.cos(latA) * Math.sin(latB) - Math.sin(latA) * Math.cos(latB) * Math.cos(longitude);
            const bearing = (Math.atan2(east,north) * 180 / Math.PI + 360) % 360;
            return {
                begin,end,bearing,
                metersPerSecond:meters * 1_000 / (end.time - begin.time),
                stationary:meters === 0,
                heading:Math.atan2(end.y - begin.y,end.x - begin.x) * 180 / Math.PI + 90
            };
        });
        const directions = ['N','NE','E','SE','S','SW','W','NW'];
        let elapsed = 0;
        let lastTime = null;
        let frame = null;
        let segmentIndex = 0;
        const initialHeading = segments.find(segment => !segment.stationary)?.heading ?? 0;
        let heading = initialHeading;

        function formatElapsed(ms) {
            const seconds = Math.floor(ms / 1_000);
            return [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
                .map(value => String(value).padStart(2,'0')).join(':');
        }

        function draw() {
            const time = start + elapsed;
            while (segmentIndex < segments.length - 1 && time >= segments[segmentIndex].end.time) segmentIndex++;
            const segment = segments[segmentIndex];
            const {begin,end} = segment;
            const ratio = (time - begin.time) / (end.time - begin.time);
            const x = begin.x + (end.x - begin.x) * ratio;
            const y = begin.y + (end.y - begin.y) * ratio;
            const bounds = svg.viewBox.baseVal;
            const displayY = (y - bounds.y) / bounds.height * svg.clientHeight;
            if (!segment.stationary) heading = segment.heading;
            car.setAttribute('transform', `translate(${x} ${y}) rotate(${heading})`);
            telemetry.style.setProperty('--replay-x', `${(x - bounds.x) / bounds.width * 100}%`);
            telemetry.style.setProperty('--replay-y', `${displayY}px`);
            telemetry.classList.toggle('below',displayY < 110);
            const speed = segment.metersPerSecond * (km ? 3.6 : 2.236936);
            speedLabel.textContent = `${speed.toFixed(1)} ${km ? 'km/h' : 'mph'} est.`;
            directionLabel.textContent = segment.stationary ? 'Stopped' :
                `${directions[Math.round(segment.bearing / 45) % 8]} · ${Math.round(segment.bearing) % 360}° true`;
            timeLabel.textContent = clock.format(time);
            elapsedLabel.textContent = `${formatElapsed(elapsed)} / ${formatElapsed(duration)}`;
            progress.value = elapsed / duration;
        }

        function tick(time) {
            const multiplier = rate.value === 'auto' ? Math.max(0.5,duration / 40_000) : Number(rate.value);
            if (lastTime !== null) elapsed = Math.min(duration,elapsed + (time - lastTime) * multiplier);
            lastTime = time;
            draw();
            if (elapsed < duration) {
                frame = requestAnimationFrame(tick);
            } else {
                frame = null;
                button.textContent = 'Replay route';
            }
        }

        button.addEventListener('click', () => {
            if (frame !== null) {
                cancelAnimationFrame(frame);
                frame = null;
                button.textContent = 'Resume replay';
                return;
            }
            if (elapsed >= duration) {
                elapsed = 0;
                segmentIndex = 0;
                heading = initialHeading;
                draw();
            }
            lastTime = null;
            button.textContent = 'Pause replay';
            frame = requestAnimationFrame(tick);
        });

        draw();
        new ResizeObserver(draw).observe(svg);
        telemetry.hidden = false;
        replay.hidden = false;
    }
}
