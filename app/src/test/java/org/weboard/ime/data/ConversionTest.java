package org.weboard.ime.data;

import org.junit.Test;
import org.weboard.core.Candidate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.*;

public class ConversionTest {
    @Test public void dubeolsikReflowsFinalConsonantsAndDeletesOneStroke() {
        assertEquals("안녕하세요", Conversion.preedit("ko-KR", "dkssudgktpdy"));
        assertEquals("한국어", Conversion.preedit("ko-KR", "ㅎㅏㄴㄱㅜㄱㅇㅓ"));
        assertEquals("과", Conversion.preedit("ko-KR", "rhk"));
        assertEquals("꼬", Conversion.preedit("ko-KR", "Rh"));
        assertEquals("갑시", Conversion.preedit("ko-KR", "rkqtl"));
        assertEquals("값", Conversion.preedit("ko-KR", "rkqt"));
        assertEquals("갑", Conversion.preedit("ko-KR", "rkq"));
        assertEquals("가", Conversion.preedit("ko-KR", "rk"));
        assertEquals("ㄱ", Conversion.preedit("ko-KR", "r"));
    }

    @Test public void romajiHandlesAmbiguousNAndGemination() {
        assertEquals("こんにちは", Conversion.preedit("ja-JP", "konnichiha"));
        assertEquals("きょう", Conversion.preedit("ja-JP", "kyou"));
        assertEquals("がっこう", Conversion.preedit("ja-JP", "gakkou"));
        assertEquals("かんい", Conversion.preedit("ja-JP", "kan'i"));
        assertEquals("にほん", Conversion.preedit("ja-JP", "nihon"));
        assertEquals("にほん", Conversion.preedit("ja-JP", "nihonn"));
        assertEquals("にほ", Conversion.preedit("ja-JP", "niho"));
        assertEquals("しゃしん", Conversion.preedit("ja-JP", "shashin"));
        assertEquals("にゅーす", Conversion.preedit("ja-JP", "nyu-su"));
        assertEquals("すし", Conversion.preedit("ja-JP", "susi"));
    }

    @Test public void separateMandarinTablesAndJoinedPhrases() throws IOException {
        Conversion.Table cn = load("zh-CN");
        Conversion.Table tw = load("zh-TW");
        assertEquals("中国", first(cn, "zh-CN", "zhongguo"));
        assertEquals("中國", first(tw, "zh-TW", "zhongguo"));
        assertEquals("你好世界", first(cn, "zh-CN", "NiHaoShiJie"));
        assertEquals("你好", first(tw, "zh-TW", "ni3hao3"));
        assertEquals("你", first(cn, "zh-CN", "ni3"));
        assertEquals("西安", first(cn, "zh-CN", "xi'an"));
        assertTrue(cn.convert("zh-CN", "p").stream().noneMatch(c -> c.exact));
        assertTrue(cn.convert("zh-CN", "zzzzzzzzzz").isEmpty());
    }

    @Test public void jyutpingAndToneNumbers() throws IOException {
        Conversion.Table hk = load("zh-HK");
        assertEquals("香港", first(hk, "zh-HK", "hoenggong"));
        assertEquals("你好", first(hk, "zh-HK", "neihou"));
        assertEquals("你好", first(hk, "zh-HK", "nei5hou2"));
        assertEquals("粵語", first(hk, "zh-HK", "jyutjyu"));
    }

    @Test public void kanaAndKanjiRemainSelectable() throws IOException {
        Conversion.Table ja = load("ja-JP");
        List<Candidate> choices = ja.convert("ja-JP", "nihongo");
        assertEquals("日本語", choices.get(0).output);
        assertEquals("ありがとう", first(ja, "ja-JP", "arigatou"));
        assertTrue(choices.stream().anyMatch(c -> c.output.equals("にほんご")));
        assertTrue(choices.stream().anyMatch(c -> c.output.equals("ニホンゴ")));
        assertTrue(ja.convert("ja-JP", "kanji").stream().anyMatch(c -> c.output.equals("漢字")));
    }

    private String first(Conversion.Table table, String tag, String keys) {
        Candidate first = table.convert(tag, keys).get(0);
        assertTrue(first.exact);
        return first.output;
    }

    private Conversion.Table load(String tag) throws IOException {
        try (InputStream in = Files.newInputStream(Paths.get("src/main/assets/conversion/" + tag + ".tsv"))) {
            return new Conversion.Table(in);
        }
    }
}
