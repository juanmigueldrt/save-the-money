// Tapa los números de cuenta y de tarjeta (ORC-550). Es la misma regla que ConceptMask de AiImport.kt y de AIImport.swift,
// y se comprueba con el mismo vector, testdata/vectors/ai_mask.json. El servidor la vuelve a pasar sobre lo que mandan
// las apps: no se fía de que ya venga tapado. Detalle de la regla: docs/decisiones/ia-al-importar.md («Tapar»).

export const CUENTA = "[cuenta]";
export const TARJETA = "[tarjeta]";

/** Espacios que pueden ir entre cifras: normal, de no separación, de cifra, fino y fino de no separación. */
const ESPACIOS = " \u00A0\u2007\u2009\u202F";
/** Signos que pueden ir entre cifras: punto, barra, guion bajo, guion y guiones tipográficos y el signo menos. */
const SIGNOS = "./_\\-\u2010-\u2015\u2212";
const UNION = `(?:[${ESPACIOS}]{1,2}|[${ESPACIOS}]?[${SIGNOS}][${ESPACIOS}]?)`;
const tarjetaTapada = new RegExp(
  `(?<![A-Za-z0-9])(?:[0-9]{4}${UNION}?)?(?:[*xX\\u2022]{2,4}${UNION}?){1,3}[0-9]{4}(?![0-9])`,
  "g",
);
const inicioIban = /(?<![A-Za-z0-9])[A-Za-z]{2}[0-9]{2}/g;

const esEspacio = (c: string) => c === " " || c === "\u00A0" || c === "\u2007" || c === "\u2009" || c === "\u202F";
const esSigno = (c: string) =>
  c === "." || c === "/" || c === "_" || c === "-" || (c >= "\u2010" && c <= "\u2015") || c === "\u2212";
const esCifra = (c: string | undefined) => c !== undefined && c >= "0" && c <= "9";
const esAlnum = (c: string | undefined) =>
  c !== undefined && ((c >= "0" && c <= "9") || (c >= "A" && c <= "Z") || (c >= "a" && c <= "z"));

function cifrasEn(t: string, i: number): number {
  let j = i;
  while (j < t.length && esCifra(t[j])) j++;
  return j - i;
}

/** Cuántos caracteres ocupa el separador que empieza en [i] (0 si no hay): `S`, `SS`, `M`, `SM`, `MS` o `SMS`. */
function union(t: string, i: number): number {
  let j = i;
  let espacios = 0;
  while (j < t.length && esEspacio(t[j]) && espacios < 2) {
    j++;
    espacios++;
  }
  if (espacios <= 1 && j < t.length && esSigno(t[j])) {
    j++;
    if (j < t.length && esEspacio(t[j])) j++;
  }
  return j - i;
}

export function tapar(texto: string): string {
  const t = taparIban(texto.replace(tarjetaTapada, TARJETA));
  let out = "";
  let i = 0;
  while (i < t.length) {
    // Las cifras tras la coma de un importe («24,99») no empiezan otra tira; con tres o más, sí.
    const empieza = esCifra(t[i]) && !(i > 0 && esCifra(t[i - 1])) &&
      !(i > 1 && t[i - 1] === "," && esCifra(t[i - 2]) && cifrasEn(t, i) <= 2);
    if (!empieza) {
      out += t[i];
      i++;
      continue;
    }
    const grupos: string[] = [];
    const uniones: string[] = [];
    let j = i;
    while (true) {
      const g = j;
      while (j < t.length && esCifra(t[j])) j++;
      grupos.push(t.substring(g, j));
      const k = union(t, j);
      if (k === 0 || j + k >= t.length || !esCifra(t[j + k])) break;
      uniones.push(t.substring(j, j + k));
      j += k;
    }
    const decimales = j + 1 < t.length && t[j] === "," && esCifra(t[j + 1]) && cifrasEn(t, j + 1) <= 2;
    out += taparTira(grupos, uniones, decimales);
    i = j;
  }
  return out;
}

function taparTira(grupos: string[], uniones: string[], decimales: boolean): string {
  let lo = 0;
  let hi = grupos.length;
  const separada = (k: number) => [...uniones[k]].some(esEspacio);
  if (decimales) {
    let a = hi - 1;
    while (a > lo && uniones[a - 1] === "." && grupos[a].length === 3) a--;
    const ok = a === hi - 1 ? grupos[a].length <= 7 : grupos[a].length >= 1 && grupos[a].length <= 3;
    if (ok && (a === lo || separada(a - 1))) hi = a;
  }
  while (true) {
    if (hi - lo >= 3 && esFecha3(grupos, uniones, lo) && (lo + 3 === hi || separada(lo + 2))) lo += 3;
    else if (hi - lo >= 2 && esFecha2(grupos, uniones, lo) && (lo + 2 === hi || separada(lo + 1))) lo += 2;
    else break;
  }
  while (true) {
    if (hi - lo >= 3 && esFecha3(grupos, uniones, hi - 3) && (hi - 3 === lo || separada(hi - 4))) hi -= 3;
    else if (hi - lo >= 2 && esFecha2(grupos, uniones, hi - 2) && (hi - 2 === lo || separada(hi - 3))) hi -= 2;
    else break;
  }
  let numero = "";
  for (let k = lo; k < hi; k++) numero += grupos[k];
  const texto = (desde: number, hasta: number) => {
    let s = "";
    for (let k = desde; k < hasta; k++) {
      if (k > desde) s += uniones[k - 1];
      s += grupos[k];
    }
    return s;
  };
  if (numero.length < 10) return texto(0, grupos.length);
  const tapado = numero.length >= 13 && numero.length <= 19 && luhn(numero) ? TARJETA : CUENTA;
  let s = texto(0, lo);
  if (lo > 0) s += uniones[lo - 1];
  s += tapado;
  if (hi < grupos.length) s += uniones[hi - 1];
  return s + texto(hi, grupos.length);
}

const esDiaMes = (dia: string, mes: string) => {
  const d = Number(dia);
  const m = Number(mes);
  return d >= 1 && d <= 31 && m >= 1 && m <= 12;
};

/** «17/12/2026», «17.12.26» o «2026-12-17»: los dos separadores iguales. */
function esFecha3(g: string[], j: string[], k: number): boolean {
  if (j[k] !== j[k + 1] || !["/", ".", "-"].includes(j[k])) return false;
  const [a, b, c] = [g[k], g[k + 1], g[k + 2]];
  return (a.length <= 2 && b.length <= 2 && (c.length === 2 || c.length === 4) && esDiaMes(a, b)) ||
    (a.length === 4 && b.length <= 2 && c.length <= 2 && esDiaMes(c, b));
}

/** «17/12». */
const esFecha2 = (g: string[], j: string[], k: number) =>
  j[k] === "/" && g[k].length <= 2 && g[k + 1].length <= 2 && esDiaMes(g[k], g[k + 1]);

function taparIban(texto: string): string {
  let out = "";
  let desde = 0;
  let busca = 0;
  while (true) {
    inicioIban.lastIndex = busca;
    const m = inicioIban.exec(texto);
    if (!m) break;
    const fin = finIban(texto, m.index);
    if (fin === null) {
      busca = m.index + 1;
      continue;
    }
    out += texto.substring(desde, m.index) + CUENTA;
    desde = fin;
    busca = fin;
  }
  return out + texto.substring(desde);
}

/** Dónde acaba el IBAN que empieza en [inicio], o nulo si no lo es. Admite un separador entre caracteres desde el cuarto. */
function finIban(texto: string, inicio: number): number | null {
  const largo = LARGO_IBAN[texto.substring(inicio, inicio + 2).toUpperCase()];
  if (largo === undefined) return null;
  let codigo = "";
  let i = inicio;
  while (codigo.length < largo && i < texto.length) {
    const c = texto[i];
    if (esAlnum(c)) {
      codigo += c.toUpperCase();
      i++;
      continue;
    }
    const k = codigo.length >= 4 ? union(texto, i) : 0;
    if (k === 0 || i + k >= texto.length || !esAlnum(texto[i + k])) break;
    i += k;
  }
  if (codigo.length !== largo || (i < texto.length && esAlnum(texto[i]))) return null;
  return mod97(codigo.substring(4) + codigo.substring(0, 4)) === 1 ? i : null;
}

function mod97(codigo: string): number {
  let resto = 0;
  for (const c of codigo) {
    const v = c >= "0" && c <= "9" ? c.charCodeAt(0) - 48 : c.charCodeAt(0) - 65 + 10;
    resto = v < 10 ? (resto * 10 + v) % 97 : (resto * 100 + v) % 97;
  }
  return resto;
}

function luhn(numero: string): boolean {
  let suma = 0;
  const cifras = [...numero].reverse();
  for (let i = 0; i < cifras.length; i++) {
    const d = cifras[i].charCodeAt(0) - 48;
    if (i % 2 === 1) {
      const x = d * 2;
      suma += x > 9 ? x - 9 : x;
    } else suma += d;
  }
  return suma % 10 === 0;
}

/** Longitud del IBAN de cada país (registro SWIFT). La misma lista que en Android e iOS. */
const LARGO_IBAN: Record<string, number> = {
  AD: 24,
  AE: 23,
  AL: 28,
  AT: 20,
  AZ: 28,
  BA: 20,
  BE: 16,
  BG: 22,
  BH: 22,
  BR: 29,
  CH: 21,
  CR: 22,
  CY: 28,
  CZ: 24,
  DE: 22,
  DK: 18,
  DO: 28,
  EE: 20,
  EG: 29,
  ES: 24,
  FI: 18,
  FO: 18,
  FR: 27,
  GB: 22,
  GE: 22,
  GI: 23,
  GL: 18,
  GR: 27,
  GT: 28,
  HR: 21,
  HU: 28,
  IE: 22,
  IL: 23,
  IS: 26,
  IT: 27,
  JO: 30,
  KW: 30,
  KZ: 20,
  LB: 28,
  LI: 21,
  LT: 20,
  LU: 20,
  LV: 21,
  MC: 27,
  MD: 24,
  ME: 22,
  MK: 19,
  MR: 27,
  MT: 31,
  MU: 30,
  NL: 18,
  NO: 15,
  PK: 24,
  PL: 28,
  PS: 29,
  PT: 25,
  QA: 29,
  RO: 24,
  RS: 22,
  SA: 24,
  SE: 24,
  SI: 19,
  SK: 24,
  SM: 27,
  TN: 24,
  TR: 26,
  UA: 29,
  VG: 24,
  XK: 20,
};
