package com.jamie.passvault;

import android.text.GetChars;
import android.text.method.PasswordTransformationMethod;
import android.view.View;

/** 全圆点密码遮罩：系统 PasswordTransformationMethod 会把最后
 *  输入的一位短暂明文回显，截图/旁观都漏。这里每一位（含
 *  最后一位、输入法组合中）恒为圆点，只有小眼睛切明文才可见。
 *  长度与原文本一一对应，光标/选择位置不受影响。 */
final class PasswordMask extends PasswordTransformationMethod {
    static final PasswordMask INSTANCE = new PasswordMask();

    private PasswordMask() {}

    @Override public CharSequence getTransformation(CharSequence source,
            View view) {
        return new DotCharSequence(source);
    }

    /** 焦点变化不揭开任何一位（系统实现会在失焦时收起回显）。 */
    @Override public void onFocusChanged(View view, CharSequence sourceText,
            boolean focused, int direction, android.graphics.Rect previouslyFocusedRect) {
    }

    static final class DotCharSequence implements CharSequence, GetChars {
        private final CharSequence source;

        DotCharSequence(CharSequence source) { this.source = source; }

        @Override public int length() { return source.length(); }

        @Override public char charAt(int index) {
            if (index < 0 || index >= source.length())
                throw new IndexOutOfBoundsException();
            return '•';
        }

        @Override public CharSequence subSequence(int start, int end) {
            return new DotCharSequence(source.subSequence(start, end));
        }

        @Override public void getChars(int start, int end, char[] dest,
                int destoff) {
            for (int i = start; i < end; i++) dest[destoff++] = '•';
        }

        @Override public String toString() {
            char[] dots = new char[source.length()];
            java.util.Arrays.fill(dots, '•');
            return new String(dots);
        }
    }
}
