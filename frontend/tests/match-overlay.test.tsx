import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { MatchOverlay } from '@/features/swipe-deck/ui/MatchOverlay';
import { render, screen } from '@testing-library/react';
import { beforeAll, describe, expect, it } from 'vitest';
import { makeCard } from './make-card';

describe('MatchOverlay', () => {
  beforeAll(() => {
    // jsdom 에는 showModal 이 없다
    HTMLDialogElement.prototype.showModal = function showModal() {
      this.open = true;
    };
  });

  const openWith = (name: string, localName: string) => {
    useSwipeStore.getState().setDeckForTest([{ ...makeCard('place-a', name), localName }]);
    useSwipeStore.getState().swipeRight();
    render(<MatchOverlay />);
  };

  it('shows the Japanese name next to the Korean one', () => {
    openWith('이치란 텐진점', '一蘭 天神店');
    expect(screen.getByRole('heading').textContent).toBe('이치란 텐진점');
    expect(screen.getByText('一蘭 天神店')).toBeTruthy();
    expect(screen.queryByText(/현지 상호명/)).toBeTruthy();
  });

  it('does not present the Korean name as the local one when no Japanese name was received', () => {
    openWith('하카타 모츠나베 오오야마 텐진', '하카타 모츠나베 오오야마 텐진');
    expect(screen.getByRole('heading').textContent).toBe('하카타 모츠나베 오오야마 텐진');
    expect(screen.queryByText(/현지 상호명/)).toBeNull();
  });
});
