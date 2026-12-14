// Generated from apps/mobile/src/lib/avatar-shapes.ts. Do not edit.
/** Every outline has matching clockwise samples, starting at twelve o'clock. */
export const AVATAR_SHAPES = ['circle', 'blob', 'square', 'pill', 'tri', 'hex', 'cloud', 'drop'];
export const SHAPES = AVATAR_SHAPES;
export const OUTLINE_SAMPLES = 48;
export const AVATAR_SHAPE_LABELS = { circle: 'Circle', blob: 'Blob', square: 'Square', pill: 'Pill', tri: 'Triangle', hex: 'Hexagon', cloud: 'Cloud', drop: 'Drop' };
export function avatarHash(value) {
    let hash = 2166136261;
    for (let i = 0; i < value.length; i++) {
        hash ^= value.charCodeAt(i);
        hash = Math.imul(hash, 16777619);
    }
    return hash >>> 0;
}
/** Preserve the original seven-shape assignment for existing bots without a saved shape. */
export function shapeFor(id) {
    const legacy = ['blob', 'drop', 'cloud', 'hex', 'pill', 'tri', 'square'];
    return legacy[avatarHash(id) % legacy.length];
}
const cross = (a, b) => a[0] * b[1] - a[1] * b[0];
function polygonRadius(dx, dy, vertices) {
    let radius = Infinity;
    for (let i = 0; i < vertices.length; i++) {
        const a = vertices[i], b = vertices[(i + 1) % vertices.length];
        const edge = [b[0] - a[0], b[1] - a[1]];
        const origin = [a[0] - 50, a[1] - 50];
        const divisor = cross([dx, dy], edge);
        if (Math.abs(divisor) < 1e-9)
            continue;
        const distance = cross(origin, edge) / divisor;
        const along = cross(origin, [dx, dy]) / divisor;
        if (distance > 0 && along >= 0 && along <= 1)
            radius = Math.min(radius, distance);
    }
    return Number.isFinite(radius) ? radius : 40;
}
function cubic(a, b, c, d, t) {
    const u = 1 - t;
    return [u ** 3 * a[0] + 3 * u * u * t * b[0] + 3 * u * t * t * c[0] + t ** 3 * d[0], u ** 3 * a[1] + 3 * u * u * t * b[1] + 3 * u * t * t * c[1] + t ** 3 * d[1]];
}
const dropCurves = [
    [[50, 5], [60, 21], [86, 41], [86, 63]],
    [[86, 63], [86, 83], [70, 94], [50, 94]],
    [[50, 94], [30, 94], [14, 83], [14, 63]],
    [[14, 63], [14, 41], [40, 21], [50, 5]],
];
const dropPolygon = dropCurves.flatMap(([a, b, c, d]) => Array.from({ length: 32 }, (_, i) => cubic(a, b, c, d, i / 32)));
function radiusFor(shape, angle) {
    const dx = Math.cos(angle), dy = Math.sin(angle);
    switch (shape) {
        case 'circle': return 43;
        case 'blob': return 42 * (1 + 0.075 * Math.sin(3 * angle + 0.8) + 0.035 * Math.cos(5 * angle - 0.4));
        case 'square': return 41 / (Math.abs(dx) ** 4.5 + Math.abs(dy) ** 4.5) ** (1 / 4.5);
        case 'pill': {
            let low = 0, high = 60;
            for (let i = 0; i < 18; i++) {
                const mid = (low + high) / 2;
                if (Math.max(Math.abs(mid * dx) - 18, 0) ** 2 + (mid * dy) ** 2 > 28 ** 2)
                    high = mid;
                else
                    low = mid;
            }
            return (low + high) / 2;
        }
        case 'tri': return polygonRadius(dx, dy, [[50, 5], [93, 88], [7, 88]]);
        case 'hex': return polygonRadius(dx, dy, [[50, 5], [90, 28], [90, 73], [50, 95], [10, 73], [10, 28]]);
        case 'drop': return polygonRadius(dx, dy, dropPolygon);
        case 'cloud': {
            const circles = [[31, 61, 24], [68, 62, 24], [31, 40, 20], [54, 31, 24], [76, 43, 17], [50, 66, 23]];
            let farthest = 0;
            for (const [x, y, r] of circles) {
                const ox = 50 - x, oy = 50 - y;
                const b = dx * ox + dy * oy;
                const discriminant = b * b - (ox * ox + oy * oy - r * r);
                if (discriminant >= 0)
                    farthest = Math.max(farthest, -b + Math.sqrt(discriminant));
            }
            return farthest;
        }
    }
}
function makeOutline(shape) {
    let points = Array.from({ length: OUTLINE_SAMPLES }, (_, index) => {
        const angle = index / OUTLINE_SAMPLES * Math.PI * 2 - Math.PI / 2;
        const r = radiusFor(shape, angle);
        return [50 + Math.cos(angle) * r, 50 + Math.sin(angle) * r];
    });
    // Round the polygon corners and cloud joins without changing point correspondences.
    const passes = shape === 'tri' || shape === 'hex' ? 2 : shape === 'cloud' || shape === 'drop' ? 1 : 0;
    for (let pass = 0; pass < passes; pass++)
        points = points.map((point, i) => {
            const previous = points[(i + points.length - 1) % points.length], next = points[(i + 1) % points.length];
            return [point[0] * 0.6 + (previous[0] + next[0]) * 0.2, point[1] * 0.6 + (previous[1] + next[1]) * 0.2];
        });
    return points.flat();
}
export const SHAPE_OUTLINES = Object.fromEntries(AVATAR_SHAPES.map((shape) => [shape, makeOutline(shape)]));
export const FACE_CENTERS = { circle: [50, 55], blob: [50, 55], square: [50, 53], pill: [50, 51], tri: [50, 66], hex: [50, 54], cloud: [50, 57], drop: [50, 65] };
export function interpolateOutline(from, to, progress) {
    'worklet';
    return from.map((coordinate, index) => coordinate + (to[index] - coordinate) * progress);
}
/** A closed cubic Catmull–Rom outline. The command topology stays identical during morphing. */
export function outlinePath(points) {
    'worklet';
    const count = points.length / 2;
    let path = `M${points[0].toFixed(2)} ${points[1].toFixed(2)}`;
    for (let i = 0; i < count; i++) {
        const previous = (i + count - 1) % count, next = (i + 1) % count, after = (i + 2) % count;
        const x1 = points[i * 2] + (points[next * 2] - points[previous * 2]) / 6;
        const y1 = points[i * 2 + 1] + (points[next * 2 + 1] - points[previous * 2 + 1]) / 6;
        const x2 = points[next * 2] - (points[after * 2] - points[i * 2]) / 6;
        const y2 = points[next * 2 + 1] - (points[after * 2 + 1] - points[i * 2 + 1]) / 6;
        path += `C${x1.toFixed(2)} ${y1.toFixed(2)} ${x2.toFixed(2)} ${y2.toFixed(2)} ${points[next * 2].toFixed(2)} ${points[next * 2 + 1].toFixed(2)}`;
    }
    return path + 'Z';
}
export function shapePath(shape) { return outlinePath(SHAPE_OUTLINES[shape]); }
