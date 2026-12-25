// 그림 두 개가 함께 쓰는 것: 화살표와, 상자 위치를 재서 긋는 선.
const ARROW = {
  right: '<svg width="18" height="12" viewBox="0 0 18 12"><path d="M0 6h11" stroke="currentColor" stroke-width="2"/><path d="M11 1l6 5-6 5z" fill="currentColor"/></svg>',
  down: '<svg width="12" height="24" viewBox="0 0 12 24"><path d="M6 0v17" stroke="currentColor" stroke-width="2"/><path d="M1 17l5 6 5-6z" fill="currentColor"/></svg>'
};
document.documentElement.dataset.theme = new URLSearchParams(location.search).get("theme") || "light";
document.querySelectorAll(".to").forEach(e => { e.innerHTML = ARROW.right; });
document.querySelectorAll(".down").forEach(e => { e.insertAdjacentHTML("afterbegin", ARROW.down); });

const box = id => {
  const r = document.getElementById(id).getBoundingClientRect();
  return { l: r.left, r: r.right, t: r.top, b: r.bottom, x: (r.left + r.right) / 2, y: (r.top + r.bottom) / 2 };
};
const svg = document.body.appendChild(document.createElementNS("http://www.w3.org/2000/svg", "svg"));
svg.id = "wires";

// points: 꺾이는 점들. 마지막 점에 화살촉을 붙인다(arrow: false 면 붙이지 않음)
function wire(points, color, { dashed = false, arrow = true } = {}) {
  const p = points.map(q => q.slice()), end = p[p.length - 1], before = p[p.length - 2];
  const dx = Math.sign(end[0] - before[0]), dy = Math.sign(end[1] - before[1]);
  let head = "";
  if (arrow) {
    const bx = end[0] - dx * 7, by = end[1] - dy * 7;
    head = `<path d="M${end} L${bx - dy * 5},${by - dx * 5} L${bx + dy * 5},${by + dx * 5}z" fill="${color}"/>`;
    end[0] = bx; end[1] = by;
  }
  svg.insertAdjacentHTML("beforeend", `<path d="M${p.join(" L")}" fill="none" stroke="${color}" stroke-width="2" stroke-linejoin="round"${dashed ? ' stroke-dasharray="5 4"' : ""}/>${head}`);
}
