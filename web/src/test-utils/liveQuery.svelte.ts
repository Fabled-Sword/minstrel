// A query result a test can change after the component has rendered, as a
// refetch would: svelte-query returns a reactive object, and this is one.
//
//   const list = liveQuery({ data: first, isPending: false, isError: false });
//   mocked(createListQuery).mockReturnValue(list.query);
//   list.set({ data: second, isPending: false, isError: false });
export function liveQuery<T extends object>(initial: T): { query: T; set: (next: T) => void } {
  const query = $state({ ...initial });
  return { query: query as T, set: (next) => Object.assign(query, next) };
}
