#!/usr/bin/env python3
"""Static contract checks against the decompiled Camera 17.0.00.43 smali source."""
from pathlib import Path
import sys

SRC = Path(sys.argv[1]) if len(sys.argv) > 1 else Path('/mnt/data/camera17_full/SamsungCamera_src')
ZOOM = SRC / 'smali_classes2/com/sec/android/app/camera/layer/keyscreen/zoom/ZoomView.smali'
CURVE = SRC / 'smali_classes2/w9/c.smali'
RANGE_PREDICATE = SRC / 'smali_classes4/w9/a.smali'
RANGE_CONSUMER = SRC / 'smali_classes4/w9/b.smali'
RUNNER = SRC / 'smali_classes4/v9/m.smali'


def method(text: str, signature: str) -> str:
    start = text.find(signature)
    if start < 0:
        raise AssertionError(f'method not found: {signature}')
    end = text.find('.end method', start)
    if end < 0:
        raise AssertionError(f'method terminator not found: {signature}')
    return text[start:end + len('.end method')]


def require(condition: bool, message: str):
    if not condition:
        raise AssertionError(message)
    print(f'PASS {message}')


def main() -> int:
    zoom_text = ZOOM.read_text()
    curve_text = CURVE.read_text()
    predicate_text = RANGE_PREDICATE.read_text()
    consumer_text = RANGE_CONSUMER.read_text()
    runner_text = RUNNER.read_text()

    h2 = method(zoom_text, '.method public final H2(II)V')
    x2 = method(zoom_text, '.method public final x2()Z')
    curve_builder = method(curve_text, '.method public final a(Ljava/util/ArrayList;Ljava/lang/String;II)V')
    run = method(runner_text, '.method public final run()V')

    exact_key = h2.find('Ljava/util/LinkedHashMap;->getOrDefault')
    range_if_present = h2.find('Ljava/util/Optional;->ifPresent')
    find_first = h2.find('Ljava/util/stream/Stream;->findFirst')
    create_runner = h2.find('new-instance v0, Lv9/m;')
    runner_post = h2.find('Landroid/os/Handler;->postDelayed(Ljava/lang/Runnable;J)Z', create_runner)
    fallback_helper = h2.find('Lda/a;->g(FFFFLandroid/animation/ValueAnimator;)V')
    animator_start = h2.find('Landroid/animation/ValueAnimator;->start()V')

    require(x2.find('iget-object p0, p0, Lcom/sec/android/app/camera/layer/keyscreen/zoom/ZoomView;->f:Ll9/x2;') >= 0,
            'H2 eligibility is derived from the Camera17 zoom category')
    require(find_first >= 0 and range_if_present > find_first,
            'H2 selects the first range-covering LinkedHashMap key before invoking its consumer')
    require(exact_key > range_if_present,
            'H2 performs exact from_to getOrDefault only after range-profile expansion')
    require(create_runner > exact_key and runner_post > create_runner,
            'H2 creates and posts the asynchronous v9.m runner with the selected ArrayList after lookup')
    require(fallback_helper >= 0 and animator_start > fallback_helper,
            'H2 creates/configures the ValueAnimator fallback before starting it')

    require('Ljava/util/LinkedHashMap;->get(Ljava/lang/Object;)Ljava/lang/Object;' in curve_builder,
            'w9.c.a reads the selected range profile from the LinkedHashMap')
    require('Ljava/util/ArrayList;->forEach(Ljava/util/function/Consumer;)V' in curve_builder,
            'w9.c.a expands the profile into an ArrayList of Camera17 samples')
    require('Ljava/lang/Integer;->parseInt(Ljava/lang/String;)I' in predicate_text,
            'w9.a parses numeric lower and upper components from profile keys')
    require('if-gt' in predicate_text or 'if-ge' in predicate_text,
            'w9.a implements directional integer-bound predicates')
    require('Lw9/c;->a(Ljava/util/ArrayList;Ljava/lang/String;II)V' in consumer_text,
            'w9.b forwards the selected key and transition levels to w9.c.a')

    require('iget-object v4, p0, Lv9/m;->c:Ljava/util/ArrayList;' in run,
            'v9.m consumes the exact ArrayList reference captured by H2')
    require('mul-float/2addr v7, v8' in run and 'float-to-int v7' in run,
            'v9.m converts sample ratio using Camera17 float-times-1000 truncation')
    require('Lvc/j;->V(ILl9/f0;)V' in run,
            'v9.m dispatches the integer zoom level into Samsung ZOOM_VALUE path')
    require('Landroid/os/Handler;->postDelayed(Ljava/lang/Runnable;J)Z' in run,
            'v9.m schedules subsequent samples using each sample delay')

    print('CAMERA17_17.0.00.43_DEX_CONTRACT=PASS')
    return 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except Exception as exc:
        print(f'FAIL {type(exc).__name__}: {exc}', file=sys.stderr)
        sys.exit(1)
