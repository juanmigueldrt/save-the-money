// deno-lint-ignore-file no-explicit-any
// Lee los vectores compartidos con Android e iOS (testdata/vectors).
export async function vector<T = any>(nombre: string): Promise<T> {
  const url = new URL(`../../../../testdata/vectors/${nombre}.json`, import.meta.url);
  return JSON.parse(await Deno.readTextFile(url));
}
