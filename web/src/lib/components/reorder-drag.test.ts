import { afterEach, describe, expect, test, vi } from 'vitest';
import { reorderDrag } from './reorder-drag';

// jsdom lays nothing out, so the row and its list get explicit geometry:
// a 560px list of 56px rows. neodrag divides by offsetWidth / rect.width
// to undo CSS scaling, so offsetWidth has to agree with the rect.
function rect(height: number): DOMRect {
  return {
    top: 0, left: 0, right: 300, bottom: height, width: 300, height,
    x: 0, y: 0, toJSON: () => ({})
  } as DOMRect;
}

function mount() {
  const list = document.createElement('div');
  const row = document.createElement('div');
  const handle = document.createElement('button');
  handle.setAttribute('data-reorder-handle', '');
  row.appendChild(handle);
  list.appendChild(row);
  document.body.appendChild(list);
  list.getBoundingClientRect = () => rect(560);
  row.getBoundingClientRect = () => rect(56);
  Object.defineProperty(row, 'offsetWidth', { value: 300 });
  return { list, row, handle };
}

function pointer(target: EventTarget, type: string, clientY: number) {
  target.dispatchEvent(new MouseEvent(type, { bubbles: true, clientX: 10, clientY, button: 0 }));
}

afterEach(() => {
  document.body.innerHTML = '';
});

describe('reorderDrag', () => {
  test('a drag past half a row moves one slot, and the row lands back in place', () => {
    const { row } = mount();
    const onMove = vi.fn();
    const action = reorderDrag(row, { onMove });

    pointer(row, 'pointerdown', 10);
    pointer(row, 'pointermove', 40);
    // 30px of a 56px row snaps to the next slot while dragging.
    expect(row.style.transform).toContain('56px');
    pointer(row, 'pointerup', 40);

    expect(onMove).toHaveBeenCalledWith(1);
    expect(row.style.transform).not.toContain('56px');
    action.destroy();
  });

  test('a drag of under half a row stays in its slot and reports nothing', () => {
    const { row } = mount();
    const onMove = vi.fn();
    const action = reorderDrag(row, { onMove });

    pointer(row, 'pointerdown', 10);
    pointer(row, 'pointermove', 30);
    pointer(row, 'pointerup', 30);

    expect(onMove).not.toHaveBeenCalled();
    action.destroy();
  });

  test('with a handle, only the handle starts a drag and takes the touch gesture', () => {
    const { row, handle } = mount();
    const onMove = vi.fn();
    const action = reorderDrag(row, { handle: '[data-reorder-handle]', onMove });

    expect(row.style.touchAction).toBe('');
    expect(handle.style.touchAction).toBe('none');

    pointer(row, 'pointerdown', 10);
    pointer(row, 'pointermove', 80);
    pointer(row, 'pointerup', 80);
    expect(onMove).not.toHaveBeenCalled();

    pointer(handle, 'pointerdown', 10);
    pointer(handle, 'pointermove', 80);
    pointer(handle, 'pointerup', 80);
    expect(onMove).toHaveBeenCalledWith(1);
    action.destroy();
  });
});
