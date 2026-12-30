/**
 * The white sheet over a map (Figma P03): it opens half way, slides up over the map to read all of it and down to see
 * more of the map. Its content scrolls once it is all the way up. A view of its own, not the usual scroll view with an
 * empty upper part: that one keeps the touches meant for the map (iOS, React Native 0.88).
 */
import { useEffect, useImperativeHandle, useRef, useState, type ReactNode, type Ref } from 'react';
import { Keyboard, Platform, Pressable, StyleSheet, View } from 'react-native';
import { GestureDetector, useNativeGesture, usePanGesture } from 'react-native-gesture-handler';
import Animated, { interpolate, useAnimatedReaction, useAnimatedRef, useAnimatedScrollHandler, useAnimatedStyle, useSharedValue, withSpring } from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { scheduleOnRN } from 'react-native-worklets';

import { useI18n } from '@/i18n/i18n';
import { colors, radius, shadow, spacing } from '@/theme/tokens';

/** Stays visible when it is pulled down. */
const PEEK = 168;
const ABOVE = 140;
/** The grip above the content. */
const GRIP = 22;
/** A flick counts for as far as it would go in this time. */
const FLICK_S = 0.18;
const SPRING = { damping: 32, stiffness: 320, mass: 0.9, overshootClamping: true };

export interface MapSheetRef {
  /** Slides up, with this part of the content, by its `y`, at the top. */
  open: (y: number) => void;
}

export function MapSheet({ ref, height, top, foot = 0, fit, gray, typed, onTop, above, children }: {
  ref?: Ref<MapSheetRef>;
  /** Of the screen without its tab bar. */
  height: number;
  /** Where the sheet begins at first. */
  top: number;
  /** Height of what lies over the end of the screen: the content can be read above it. */
  foot?: number;
  /** Content that needs less leaves more of the map to be seen. */
  fit?: boolean;
  /** Under white cards. */
  gray?: boolean;
  /** Something is typed in it: goes up as far as it can while the keyboard is there. */
  typed?: boolean;
  /** Where it begins after all. */
  onTop?: (top: number) => void;
  /** Sits on the map and moves with the sheet. */
  above?: ReactNode;
  children: ReactNode;
}) {
  const { m } = useI18n();
  const insets = useSafeAreaInsets();
  const scroll = useAnimatedRef<Animated.ScrollView>();
  // How far the sheet is from being all the way up.
  const [content, setContent] = useState<number | null>(null);
  const space = height - insets.top;
  const all = fit && content !== null ? Math.max(0, space - GRIP - content) : 0;
  const half = Math.max(top - insets.top, all);
  const low = Math.max(half, space - PEEK - foot);
  const y = useSharedValue(half);
  const rest = useSharedValue(half);
  const scrolled = useSharedValue(0);
  const from = useSharedValue(half);
  const base = useSharedValue(0);
  const [up, setUp] = useState(false);

  useAnimatedReaction(
    () => y.get() < all + 1,
    (now, before) => {
      if (now !== before) scheduleOnRN(setUp, now);
    },
  );

  const native = useNativeGesture({});
  const pan = usePanGesture({
    simultaneousWith: native,
    activeOffsetY: [-8, 8],
    // Sideways is for the ride cards.
    failOffsetX: [-14, 14],
    onActivate: (event) => {
      from.set(y.get());
      base.set(event.translationY);
    },
    onUpdate: (event) => {
      if (y.get() <= all && scrolled.get() > 0) {
        // The content moves; the sheet follows only from where it reaches its top.
        from.set(all);
        base.set(event.translationY);
        return;
      }
      y.set(Math.min(low, Math.max(all, from.get() + event.translationY - base.get())));
    },
    onDeactivate: (event) => {
      if (y.get() <= all) {
        rest.set(all);
        return;
      }
      const aim = y.get() + event.velocityY * FLICK_S;
      const stop = [all, half, low].reduce((best, one) => (Math.abs(one - aim) < Math.abs(best - aim) ? one : best));
      rest.set(stop);
      y.set(withSpring(stop, SPRING));
    },
  });

  // Other content needs another height: a sheet at rest there goes along, one the person has moved stays.
  const before = useRef(half);
  const settled = useRef(false);
  useEffect(() => {
    const was = before.current;
    before.current = half;
    onTop?.(half + insets.top);
    if (was === half || rest.get() !== was) return;
    rest.set(half);
    y.set(settled.current ? withSpring(half, SPRING) : half);
    settled.current = true;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [half]);

  useEffect(() => {
    if (!typed) return;
    const [show, hide] = Platform.OS === 'ios' ? (['keyboardWillShow', 'keyboardWillHide'] as const) : (['keyboardDidShow', 'keyboardDidHide'] as const);
    const shown = Keyboard.addListener(show, () => y.set(withSpring(0, SPRING)));
    const hidden = Keyboard.addListener(hide, () => y.set(withSpring(rest.get(), SPRING)));
    return () => {
      shown.remove();
      hidden.remove();
    };
  }, [typed, rest, y]);

  const onScroll = useAnimatedScrollHandler((event) => {
    scrolled.set(event.contentOffset.y);
  });
  const moved = useAnimatedStyle(() => ({ transform: [{ translateY: y.get() }] }));
  // Under the clock only once the sheet is up there.
  const cover = useAnimatedStyle(() => ({ opacity: interpolate(y.get(), [0, 12], [1, 0], 'clamp') }));
  const hidden = useAnimatedStyle(() => ({ transform: [{ translateY: y.get() }], opacity: all < half ? interpolate(y.get(), [all + (half - all) * 0.4, all + (half - all) * 0.8], [0, 1], 'clamp') : 1 }));

  useImperativeHandle(ref, () => ({
    open: (at) => {
      rest.set(all);
      y.set(withSpring(all, SPRING));
      scroll.current?.scrollTo({ y: at, animated: true });
    },
  }));

  const toggle = () => {
    if (up) scroll.current?.scrollTo({ y: 0, animated: false });
    const to = up ? half : all;
    rest.set(to);
    y.set(withSpring(to, SPRING));
  };

  return (
    <>
      <Animated.View pointerEvents={up && all < half ? 'none' : 'box-none'} style={[styles.above, { top: insets.top - ABOVE }, hidden]}>
        {above}
      </Animated.View>
      <GestureDetector gesture={pan}>
        <Animated.View style={[styles.sheet, gray && styles.gray, { top: insets.top, height: height - insets.top }, moved]}>
          <Pressable accessibilityRole="button" accessibilityLabel={up ? m.home.sheetDown : m.home.sheetUp} hitSlop={{ left: 80, right: 80, top: 8 }} onPress={toggle} style={styles.grip}>
            <View style={styles.handle} />
          </Pressable>
          <GestureDetector gesture={native}>
            <Animated.ScrollView
              ref={scroll}
              scrollEnabled={up && all === 0}
              bounces={false}
              overScrollMode="never"
              onScroll={onScroll}
              scrollEventThrottle={16}
              showsVerticalScrollIndicator={false}
              onContentSizeChange={(_, size) => setContent(size)}
              contentContainerStyle={[styles.content, foot > 0 && { paddingBottom: foot + spacing.lg }]}>
              {children}
            </Animated.ScrollView>
          </GestureDetector>
        </Animated.View>
      </GestureDetector>
      <Animated.View pointerEvents="none" style={[styles.cover, gray && styles.gray, { height: insets.top + 1 }, cover]} />
    </>
  );
}

const styles = StyleSheet.create({
  above: { position: 'absolute', left: 0, right: 0, height: ABOVE, paddingBottom: spacing.md + spacing.xxs, justifyContent: 'flex-end' },
  sheet: { position: 'absolute', left: 0, right: 0, backgroundColor: colors.white, borderTopLeftRadius: radius.xl, borderTopRightRadius: radius.xl, ...shadow.sheet },
  gray: { backgroundColor: colors.bg },
  grip: { alignItems: 'center', paddingTop: 10, paddingBottom: spacing.sm },
  handle: { width: 36, height: 4, borderRadius: 2, backgroundColor: colors.handle },
  content: { paddingTop: spacing.sm, paddingBottom: spacing.xxl, gap: spacing.lg },
  cover: { position: 'absolute', top: 0, left: 0, right: 0, backgroundColor: colors.white },
});
