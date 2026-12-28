import { useId, useLayoutEffect, useRef } from "react";
import { store } from "../lib/store";

const BRAND_D = "M16 22C31 22 43 19 52 27C60 34 62 44 57 55C48 75 32 79 14 76Q12 75 12 72L13 62Q13 59 16 59C29 60 39 55 46 45Q48 42 44 44C35 50 27 50 20 43C15 38 13 31 13 25Q13 22 16 22Z";

function GlassArc({ left }: { left: boolean }) {
  const id = useId();
  const colors: [number, string, number][] = left
    ? [[0,"#d8f2ff",.96],[.28,"#79b8fb",.88],[.62,"#2a72d8",.76],[.86,"#5cc8ff",.86],[1,"#e8fbff",.95]]
    : [[0,"#ffffff",.98],[.3,"#d6eeff",.92],[.62,"#8fd0ff",.78],[.88,"#cdeeff",.92],[1,"#ffffff",.98]];
  return <svg className="arc-glass" viewBox="3 15 68 69" aria-hidden="true">
    <defs>
      <linearGradient id={`${id}-gBody`} x1="0" y1="0" x2="1" y2="1">{colors.map(([offset, color, opacity]) => <stop key={offset} offset={offset} stopColor={color} stopOpacity={opacity} />)}</linearGradient>
      <linearGradient id={`${id}-gRim`} x1="0" y1="0" x2="1" y2="1">
        <stop offset="0" stopColor="#ffffff"/><stop offset=".38" stopColor="#c4ecff" stopOpacity=".25"/>
        <stop offset=".72" stopColor="#7fd0ff" stopOpacity=".4"/><stop offset="1" stopColor="#ffffff"/>
      </linearGradient>
      <linearGradient id={`${id}-gSheen`} x1="0" y1="0" x2="1" y2="1">
        <stop offset=".15" stopColor="#ffffff" stopOpacity="0"/><stop offset=".46" stopColor="#ffffff" stopOpacity=".32"/>
        <stop offset=".56" stopColor="#ffffff" stopOpacity=".05"/><stop offset=".85" stopColor="#ffffff" stopOpacity="0"/>
      </linearGradient>
      <filter id={`${id}-fGlow`} x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="5.5"/></filter>
      <filter id={`${id}-fSoft`} x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation="1.4"/></filter>
      <clipPath id={`${id}-cClip`}><path d={BRAND_D}/></clipPath>
    </defs>
    <g transform={left ? undefined : "rotate(180 37 49.5)"}>
      <path d={BRAND_D} fill={left ? "#38a8ff" : "#a8e6ff"} opacity=".42" filter={`url(#${id}-fGlow)`} transform="translate(0 3)"/>
      <path d={BRAND_D} fill={`url(#${id}-gBody)`}/>
      <g clipPath={`url(#${id}-cClip)`}>
        <path d={BRAND_D} fill="none" stroke="#0b3570" strokeWidth="7" opacity=".32" filter={`url(#${id}-fSoft)`} transform="translate(-2.5 3)"/>
        <path d={BRAND_D} fill="none" stroke="#ffffff" strokeWidth="5" opacity=".72" filter={`url(#${id}-fSoft)`} transform="translate(2 -2.5)"/>
        <rect x="2" y="10" width="76" height="80" fill={`url(#${id}-gSheen)`}/>
      </g>
      <path d={BRAND_D} fill="none" stroke={`url(#${id}-gRim)`} strokeWidth="1.5" opacity=".96"/>
      <path d="M18 24.5 C30 24 41 23 49 28" fill="none" stroke="#ffffff" strokeWidth="2.1" strokeLinecap="round" opacity=".85"/>
    </g>
  </svg>;
}

export function ConnectionMark() {
  const root = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => mountMark(root.current!), []);
  return <div className="connection-mark" ref={root} aria-hidden>
    <div className="arc-tilt">
      <GlassArc left />
      <GlassArc left={false} />
      <canvas width="400" height="280" />
    </div>
  </div>;
}

// 会话切换立即卸载主页，只保留短暂的、不接收输入的余波。
function releaseWave(rect: DOMRect) {
  for (const delay of [0, 120, 230]) {
    const ring = document.createElement("div");
    ring.className = "connection-wave";
    ring.setAttribute("aria-hidden", "true");
    Object.assign(ring.style, {
      left: rect.left + "px", top: rect.top + "px", width: rect.width + "px", height: rect.height + "px",
    });
    document.body.append(ring);
    const animation = ring.animate([
      { transform: "scale(.58)", opacity: 0 },
      { opacity: .95, offset: .16 },
      { transform: "scale(1.7)", opacity: 0 },
    ], { duration: 610, delay, easing: "ease-out", fill: "both" });
    animation.onfinish = animation.oncancel = () => ring.remove();
  }
}

function mountMark(host: HTMLElement) {
  const tilt = host.querySelector<HTMLElement>(".arc-tilt")!;
  const [left, right] = Array.from(host.querySelectorAll("svg"));
  const canvas = host.querySelector("canvas")!;
  const context = canvas.getContext("2d");
  if (!context) return;
  const ctx = context;
  ctx.setTransform(1, 0, 0, 1, 200, 140);
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  const initialSessions = store.get().sessions;
  let frame = 0, last = 0, nx = 0, ny = 0, active = false;
  let { busy, code } = store.get().draft;
  const clamp = (v: number, a: number, b: number) => Math.max(a, Math.min(b, v));
  const mkS = (x = 0) => ({ x, v: 0 });
  function spring(s: ReturnType<typeof mkS>, target: number, k: number, c: number, dt: number) {
    const steps = Math.max(1, Math.ceil(dt / 0.007));
    const h = dt / steps;
    for (let i = 0; i < steps; i++) {
      s.v += (-k * (s.x - target) - c * s.v) * h;
      s.x += s.v * h;
    }
    return s.x;
  }

  const sRx = mkS(), sRy = mkS(), sSep = mkS(68);
  const measure = document.createElementNS("http://www.w3.org/2000/svg","path");
  let time = 0, phase = 0, field = 0;
  function smooth(value: number) {
    const u = clamp(value, 0, 1);
    return u*u*(3-2*u);
  }
  function glow(x: number, y: number, radius: number, color: string, strength: number) {
    const g = ctx.createRadialGradient(x,y,0,x,y,radius);
    g.addColorStop(0,color);
    g.addColorStop(1,color+"00");
    ctx.globalAlpha = strength*field;
    ctx.fillStyle = g;
    ctx.fillRect(x-radius,y-radius,2*radius,2*radius);
  }
  function stroke(path: Path2D, color: string, width: number, opacity: number) {
    ctx.globalAlpha = opacity*field;
    ctx.strokeStyle = color;
    ctx.lineWidth = width;
    ctx.stroke(path);
  }
  function tick(now: number) {
    frame = 0;
    const dt = Math.min(.045, (now-last)/1000);
    last = now;
    const alignment = Math.exp(-7*ny*ny);
    const attraction = active ? alignment * Math.exp(-1.32*nx*nx) : 0;
    const rest = 68 - code.length*1.4 - (busy ? 7 : 0);
    const target = rest + (37-rest)*attraction;
    const sep = reduced.matches ? rest : spring(sSep, target, 105, 16, dt);
    const rx = reduced.matches ? 0 : spring(sRx, -ny*10,95,13,dt);
    const ry = reduced.matches ? 0 : spring(sRy, nx*14,95,13,dt);
    tilt.style.transform = `rotateX(${rx}deg) rotateY(${ry}deg)`;
    // 124 × 112 的玻璃片和 400 × 280 的画布共用一套坐标。
    left.style.transform = `translateX(${-sep/124*100}%)`;
    right.style.transform = `translateX(${sep/124*100}%)`;
    field = smooth((64-sep)/27);
    const join = smooth((60-sep)/15);
    const release = smooth((45-sep)/8);
    time += dt;
    if (join === 1) phase += dt*(.26+.38*release+(busy ? .22 : 0));
    else phase = 0;
    tilt.style.setProperty("--energy", String(field));
    draw(sep, join, release);
    // 静止时只用 CSS 呼吸，离开主页不保留逐帧任务。
    if (!reduced.matches && (join === 1 || Math.abs(sep-target) > .02 ||
        Math.abs(rx+ny*10) > .02 || Math.abs(ry-nx*14) > .02 ||
        Math.max(Math.abs(sSep.v), Math.abs(sRx.v), Math.abs(sRy.v)) > .1)) wake();
  }

  function draw(sep: number, join: number, release: number) {
    const light = document.documentElement.dataset.theme === "light";
    const blue = light ? "#0875db" : "#37b6ff";
    const ice = light ? "#009bc9" : "#67fff4";
    const white = light ? "#1477ca" : "#efffff";
    ctx.clearRect(-200,-140,400,280);
    if (field === 0) return;
    ctx.globalCompositeOperation = light ? "source-over" : "lighter";
    ctx.lineCap = ctx.lineJoin = "round";
    const x = sep+34, y = 38;
    // Each half follows a glass arc, then crosses to the opposite tip.
    const bend = 19+5*Math.sin(time*2.5);
    function bridge(side: number, offset: number) {
      const path = new Path2D();
      path.moveTo(-side*x,-side*y);
      path.bezierCurveTo(-side*(x-26),-side*(y+bend+offset),
        side*(x-35),-side*(y+bend-offset),side*x,-side*y);
      return path;
    }
    for (const side of [-1,1]) {
      ctx.save();
      ctx.beginPath();
      const gap = x*(1-join)**2;
      ctx.rect(-200,-130,200-gap,260);
      ctx.rect(gap,-130,200-gap,260);
      if (join < 1) ctx.clip();
      for (let i=-2; i<=2; i++) {
        const path = bridge(side, i*(7+5*Math.sin(time*3+i)));
        if (!i) {
          stroke(path,blue,13,.075);
          stroke(path,ice,5,.16);
        }
        stroke(path,i ? blue : white,i ? .72 : 1.3,i ? .39 : .74);
      }
      ctx.restore();
    }
    // Smoothly expanding wavefronts retain the four lobes of the source.
    function wave(u: number, power: number) {
      const spread = 1-(1-u)**2;
      const fade = Math.sin(Math.PI*u)**.7*(1-u)*power;
      const path = new Path2D();
      for (let i=0;i<=128;i++) {
        const a = i*Math.PI/64;
        const ripple = 1-.073*Math.cos(4*a)+.026*Math.sin(6*a-time*3+u*5);
        const px = (x+12+74*spread)*Math.cos(a)*ripple;
        const py = (51+65*spread)*Math.sin(a)*ripple;
        if (i) path.lineTo(px,py); else path.moveTo(px,py);
      }
      path.closePath();
      stroke(path,blue,6,fade*.12);
      stroke(path,ice,1.15,fade*.68);
    }
    if (join === 1) {
      wave(phase%1,release);
      if (phase>.5) wave((phase+.5)%1,.68*release);
    }
    // Measure the changing half-loop so both luminous tails meet across the seam.
    const top = `M${-x} ${-y} C${-x+26} ${-y-bend} ${x-35} ${-y-bend} ${x} ${-y}`;
    function glassArc(side: number) {
      return `C${side*(sep-4)} ${-side*39} ${side*(sep-24)} ${-side*19} ${side*(sep-21)} 0
              C${side*(sep-18)} ${side*31} ${side*(sep-2)} ${side*38} ${side*x} ${side*y}`;
    }
    const arc = glassArc(1);
    measure.setAttribute("d",top+arc);
    const length = measure.getTotalLength();
    const circuit = new Path2D(top+arc+
      `C${x-26} ${y+bend} ${-x+35} ${y+bend} ${-x} ${y} ${glassArc(-1)} Z`);
    for (const side of [-1,1]) {
      ctx.save();
      ctx.scale(side,side);
      if (join === 1) {
        for (let i=12;i>=0;i--) {
          const trail = 5+i*5;
          ctx.setLineDash([trail,2*length-trail]);
          ctx.lineDashOffset = trail-(phase%1)*length;
          stroke(circuit,i<3 ? "#ffffff" : ice,2+i*.42,i<3 ? .68 : .075);
        }
        ctx.setLineDash([]);
      }
      for (const sign of [-1,1]) {
        const heat = (.5+.5*Math.cos(2*Math.PI*(phase-(sign===1 ? .56 : 0))))**5;
        glow(sign*x,-y,15+heat*13,ice,.38+heat*.38);
        glow(sign*x,-y,4+heat*3,"#ffffff",1);
        if (release === 0) continue;
        for (let i=0;i<8;i++) {
          const u = (phase*.93+i*.618+sign*.13+1)%1;
          const theta = .54+.49*Math.sin(i*43+sign)+.14*Math.sin(time*2+i);
          const r = (68+22*Math.cos(i*7))*(1-(1-u)**1.6);
          const px = sign*(x+r*Math.cos(theta)), py = -y-r*Math.sin(theta);
          const alpha = Math.sin(u*Math.PI)*(1-u)*release;
          glow(px,py,3,blue,alpha*.6);
          ctx.globalAlpha = alpha;
          ctx.fillStyle = white;
          ctx.beginPath();
          ctx.arc(px,py,.6+(i%3)*.32,0,Math.PI*2);
          ctx.fill();
        }
      }
      ctx.restore();
    }
  }
  function wake() {
    if (!frame && !document.hidden) frame = requestAnimationFrame(tick);
  }
  function reset() {
    nx = ny = 0;
    active = false;
    wake();
  }
  function move(e: PointerEvent) {
    if (reduced.matches) return;
    const box = host.getBoundingClientRect();
    const radius = Math.max(86, box.width);
    nx = clamp((e.clientX-box.left-box.width/2)/radius, -1.6, 1.6);
    ny = clamp((e.clientY-box.top-box.height/2)/(radius*.72), -1.6, 1.6);
    active = true;
    wake();
  }
  function up(e: PointerEvent) {
    if (e.pointerType !== "mouse") reset();
  }
  const unsubscribe = store.subscribe(() => {
    const draft = store.get().draft;
    if (draft.busy === busy && draft.code === code) return;
    ({ busy, code } = draft);
    wake();
  });
  const events = new AbortController();
  const options = { signal: events.signal };
  const home = host.closest<HTMLElement>(".home")!;
  home.addEventListener("pointermove", move, options);
  home.addEventListener("pointerleave", reset, options);
  home.addEventListener("pointercancel", reset, options);
  home.addEventListener("pointerup", up, options);
  home.addEventListener("scroll", reset, { ...options, capture: true });
  window.addEventListener("blur", reset, options);
  window.addEventListener("resize", reset, options);
  document.addEventListener("visibilitychange", reset, options);
  reduced.addEventListener("change", reset, options);
  tick(performance.now());
  return () => {
    events.abort();
    unsubscribe();
    cancelAnimationFrame(frame);
    const { view, sessions } = store.get();
    const opened = sessions.find(s => s.id === view);
    if (opened && opened.sid !== null && !initialSessions.includes(opened) && !reduced.matches && !document.hidden) {
      releaseWave(host.getBoundingClientRect());
    }
  };
}
