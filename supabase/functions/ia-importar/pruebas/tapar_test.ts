import { assertEquals } from "@std/assert";
import { tapar } from "../tapar.ts";
import { vector } from "./vectores.ts";

const v = await vector("ai_mask");

for (const caso of v.vectors) {
  Deno.test(`tapar: ${caso.name}`, () => assertEquals(tapar(caso.input), caso.output));
}

Deno.test("tapar: cada separador entre los grupos de cada número", () => {
  for (const sep of v.separators.separators as string[]) {
    for (const n of v.separators.numbers as { groups: string[]; output: string }[]) {
      const texto = `PAGO ${n.groups.join(sep)} FIN`;
      const tapado = tapar(texto);
      assertEquals(tapado, `PAGO ${n.output} FIN`, JSON.stringify(texto));
      const soloCifras = tapado.replace(/[^0-9]/g, "");
      assertEquals(soloCifras.length < 10, true, JSON.stringify(texto));
    }
  }
});

Deno.test("tapar: lo ya tapado no cambia", () => {
  for (const caso of v.vectors) assertEquals(tapar(caso.output), caso.output, caso.name);
});
