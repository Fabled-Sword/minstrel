// Drag-to-reorder for a row in a vertical list, shared by the playlist and
// queue rows. Wraps @neodrag/svelte with the three things a list
// needs that neodrag does not do on its own:
//
// - The row moves in whole-row steps, so it visibly snaps into the slot it
//   will land in. neodrag's own `grid` rounds with Math.ceil, which jumps a
//   full row down on a 1px drag but needs a full row to move up, so the
//   snapping is done here in `transform` with offsetToDelta's rounding.
// - The row goes back to translate 0 on drop. Left uncontrolled, neodrag
//   keeps the drop offset, and once the list re-renders in its new order
//   that offset leaves the row sitting between two slots.
// - Only the handle takes the touch gesture. neodrag sets touch-action:none
//   on the whole node, which stops a touch screen scrolling the list from
//   any row it is dragged from; with a handle, the row scrolls normally.

import { draggable, type DragOptions } from '@neodrag/svelte';
import { offsetToDelta } from './queue-row-math';

export type ReorderDragOptions = {
  disabled?: boolean;
  /** Selector for the drag handle inside the row. Omit to drag from anywhere. */
  handle?: string;
  /** Called on drop with the whole number of rows moved (never 0). */
  onMove: (delta: number) => void;
};

const FALLBACK_ROW_HEIGHT = 56;

export function reorderDrag(node: HTMLElement, initial: ReorderDragOptions | null) {
  let opts = initial;
  let rowHeight = FALLBACK_ROW_HEIGHT;
  let instance: ReturnType<typeof draggable> | null = null;

  function handleEl(): HTMLElement | undefined {
    if (!opts?.handle) return undefined;
    return node.querySelector<HTMLElement>(opts.handle) ?? undefined;
  }

  function build(): DragOptions {
    return {
      axis: 'y',
      bounds: 'parent',
      disabled: opts?.disabled ?? false,
      handle: handleEl(),
      // Controlled at {0, 0}: every update() puts the row back in its slot.
      position: { x: 0, y: 0 },
      transform: ({ offsetY }) =>
        `translate3d(0, ${offsetToDelta(offsetY, rowHeight) * rowHeight}px, 0)`,
      onDragStart: ({ rootNode }) => {
        const h = rootNode.getBoundingClientRect().height;
        if (h > 0) rowHeight = h;
      },
      onDragEnd: ({ offsetY }) => {
        const delta = offsetToDelta(offsetY, rowHeight);
        instance?.update?.(build());
        if (delta !== 0) opts?.onMove(delta);
      }
    };
  }

  function touchToHandle() {
    const handle = handleEl();
    if (!handle) return;
    node.style.touchAction = '';
    handle.style.touchAction = 'none';
  }

  function attach() {
    if (!opts || instance) return;
    instance = draggable(node, build());
    touchToHandle();
  }

  attach();

  return {
    update(next: ReorderDragOptions | null) {
      opts = next;
      if (!opts) {
        instance?.destroy?.();
        instance = null;
        node.style.touchAction = '';
        node.style.transform = '';
        return;
      }
      if (instance) {
        instance.update?.(build());
        touchToHandle();
      } else {
        attach();
      }
    },
    destroy() {
      instance?.destroy?.();
      instance = null;
    }
  };
}
