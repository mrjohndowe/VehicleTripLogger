document.getElementById('printing')?.addEventListener('click', () => window.print());

const replay = document.querySelector('[data-trip-replay]');
if (replay) {
    const map = replay.closest('figure');
    const path = map.querySelector('[data-trip-path]');
    const car = map.querySelector('[data-trip-car]');
    const button = replay.querySelector('[data-replay-button]');
    const progress = replay.querySelector('progress');
    const length = path.getTotalLength();

    if (length > 0) {
        const duration = Math.max(6_000, Math.min(16_000, length * 16));
        let elapsed = 0;
        let lastTime = null;
        let frame = null;

        function draw() {
            const distance = Math.min(1, elapsed / duration) * length;
            const point = path.getPointAtLength(distance);
            const before = path.getPointAtLength(Math.max(0, distance - 2));
            const after = path.getPointAtLength(Math.min(length, distance + 2));
            const heading = Math.atan2(after.y - before.y, after.x - before.x) * 180 / Math.PI + 90;
            car.setAttribute('transform', `translate(${point.x} ${point.y}) rotate(${heading})`);
            progress.value = distance / length;
        }

        function tick(time) {
            if (lastTime !== null) elapsed += time - lastTime;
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
                draw();
            }
            lastTime = null;
            button.textContent = 'Pause replay';
            frame = requestAnimationFrame(tick);
        });

        draw();
        replay.hidden = false;
    }
}
