// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import static org.junit.Assert.*;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Test;

public class BookTest {
    private final List<File> temporary = new ArrayList<>();

    @After public void cleanup() {
        for (File file : temporary) delete(file);
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }

    private Book load(String name, byte[] bytes, String encoding) throws Exception {
        File dir = Files.createTempDirectory("qidu-book-test").toFile();
        temporary.add(dir);
        Files.write(new File(dir, "raw").toPath(), bytes);
        Book.build(dir, name, encoding);
        return Book.open(dir);
    }

    @Test public void chapterBoundariesAndNonSequentialReads() throws Exception {
        String body = "夜色里的灯光。🌙\n".repeat(3500);
        String text = "开场\n第一章 雨停\n" + body + "第二章 晴天\n" + body;
        Book b = load("window.txt", text.getBytes(StandardCharsets.UTF_8), null);
        try {
            assertEquals(2, b.chapters.length);
            assertEquals(-1, b.chapterIndex(0));
            assertEquals(0, b.chapterIndex(b.chapters[1]-1));
            assertEquals(1, b.chapterIndex(b.chapters[1]));
            assertEquals(text, allText(b));
            for (int i=b.rows.size()-1; i>=0; i--) {
                Book.Row row=b.rows.get(i);
                assertEquals(text.substring(row.start,row.start+row.len),b.read(i));
            }
        } finally { b.close(); }
    }

    private static String allText(Book book) throws Exception {
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < book.rows.size(); i++) all.append(book.read(i));
        return all.toString();
    }

    @Test public void utf8BomChaptersAndUtf16OffsetsSurviveIndexing() throws Exception {
        String source = "\uFEFF序章 雨停\r\n雨停时，最后一班车正好进站。🌧️\r\n"
                + "第 27 章 下雨以前\r\n第27章中段定位句。\r\n"
                + "第 80 章 回到原处\r\n第80章定位句。雨停时，最后一班车正好进站。\r\n";
        byte[] utf8 = source.getBytes(StandardCharsets.UTF_8);
        Book book = load("novel.txt", utf8, null);
        try {
            String decoded = allText(book);
            assertFalse(decoded.startsWith("\uFEFF"));
            assertTrue(decoded.contains("🌧️"));
            assertTrue(book.toc.containsValue("第 27 章 下雨以前"));
            assertTrue(book.toc.containsValue("第 80 章 回到原处"));
            int locator = decoded.indexOf("第80章定位句");
            int row = book.find(locator);
            String locatorText = "第80章定位句";
            int inRow = locator - book.rows.get(row).start;
            assertEquals(locatorText, book.read(row).substring(inRow, inRow + locatorText.length()));
            assertFalse("sentence text beginning with a chapter number is not a heading",
                    book.toc.containsValue("第80章定位句。雨停时，最后一班车正好进站。"));
        } finally { book.close(); }
    }

    @Test public void gb18030IsDetectedAndDecoded() throws Exception {
        String source = "第一章 雨停\n雨停时，最后一班车正好进站。\n";
        Book book = load("gbk.txt", source.getBytes(Charset.forName("GB18030")), null);
        try {
            assertEquals("GB18030", book.encoding);
            assertTrue(allText(book).contains("最后一班车"));
        } finally { book.close(); }
    }

    @Test public void gb18030IsRetriedWhenThePrefixIsAscii() throws Exception {
        byte[] prefix = new byte[70000];
        java.util.Arrays.fill(prefix, (byte) 'a');
        byte[] tail = "\n最后一班车正好进站。".getBytes(Charset.forName("GB18030"));
        ByteArrayOutputStream input = new ByteArrayOutputStream();
        input.write(prefix); input.write(tail);
        Book book = load("late-gbk.txt", input.toByteArray(), null);
        try {
            assertEquals("GB18030", book.encoding);
            assertTrue(allText(book).contains("最后一班车正好进站。"));
        } finally { book.close(); }
    }

    @Test public void utf16BomIsRemovedWithoutChangingCharacterCoordinates() throws Exception {
        String source = "\uFEFF第 2 章 雨停\r\n🌧️最后一班车进站。\r\n";
        byte[] body = source.substring(1).getBytes(StandardCharsets.UTF_16LE);
        byte[] bytes = new byte[body.length + 2];
        bytes[0] = (byte) 0xff; bytes[1] = (byte) 0xfe;
        System.arraycopy(body, 0, bytes, 2, body.length);
        Book book = load("utf16.txt", bytes, null);
        try {
            assertEquals("UTF-16LE", book.encoding);
            assertEquals(source.substring(1), allText(book));
            assertTrue(book.toc.containsValue("第 2 章 雨停"));
        } finally { book.close(); }
    }

    @Test public void longLinesAreChunkedWithoutLosingText() throws Exception {
        char[] chars = new char[5000];
        java.util.Arrays.fill(chars, '雨');
        String longLine = new String(chars);
        String source = longLine + "\n第 2 章 之后\n结束。\n";
        Book book = load("long.txt", source.getBytes(StandardCharsets.UTF_8), null);
        try {
            assertEquals(source, allText(book));
            assertTrue(book.rows.size() > 2);
            assertTrue(book.toc.containsValue("第 2 章 之后"));
        } finally { book.close(); }
    }

    @Test public void epubSpineImagesAndInternalLinksAreIndexed() throws Exception {
        File dir = Files.createTempDirectory("qidu-epub-test").toFile();
        temporary.add(dir);
        try (InputStream sample = getClass().getResourceAsStream("/sample.epub")) {
            assertNotNull(sample);
            Files.copy(sample, new File(dir, "raw").toPath());
        }
        Book.build(dir, "sample.epub", null);
        Book book = Book.open(dir);
        try {
            assertEquals("sample.epub", book.name);
            assertNull(book.encoding);
            assertTrue(book.toc.values().toString(), book.toc.values().toString().contains("第一章 雨停"));
            assertTrue(book.toc.values().toString(), book.toc.values().toString().contains("第二章 继续"));
            assertTrue(book.rows.stream().anyMatch(row -> row.image != null));
            assertTrue(book.links.containsKey("OEBPS/Text/ch1.xhtml#note"));
            assertTrue(book.links.containsKey("OEBPS/Text/ch1.xhtml#ref"));
            assertTrue(allText(book).contains("最后一班车正好进站"));
        } finally { book.close(); }
    }

    @Test public void imageBoundsAndHrefQueriesAreSafe() throws Exception {
        assertTrue(Book.safeImageDimensions(4000, 4000));
        assertFalse(Book.safeImageDimensions(10000, 10000));
        assertFalse(Book.safeImageDimensions(0, 20));
        int sample = Book.imageSampleSize(8000, 6000, 1000, 1600);
        assertTrue(sample >= 4);
        assertEquals("OEBPS/Images/cover.png#cover", Book.resolve(
                "OEBPS/Text/ch1.xhtml", "../Images/cover.png?width=2#cover"));
    }

    @Test public void everyXhtmlHeadingAppearsInTheNavigationList() throws Exception {
        File dir = Files.createTempDirectory("qidu-multi-heading-test").toFile();
        temporary.add(dir);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(new File(dir, "raw")))) {
            entry(zip, "META-INF/container.xml", "<container xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"book.opf\"/></rootfiles></container>");
            entry(zip, "book.opf", "<package xmlns=\"http://www.idpf.org/2007/opf\"><metadata/><manifest><item id=\"c\" href=\"Text/ch.xhtml\"/></manifest><spine><itemref idref=\"c\"/></spine></package>");
            entry(zip, "Text/ch.xhtml", "<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><h1>第一章 雨停</h1><p>正文。</p><h2>第二节 回家</h2><p>后续正文。</p></body></html>");
        }
        Book.build(dir, "multi.epub", null);
        Book book = Book.open(dir);
        try {
            assertTrue(book.toc.containsValue("第一章 雨停"));
            assertTrue(book.toc.containsValue("第二节 回家"));
        } finally { book.close(); }
    }

    @Test public void externalDoctypeIsRemovedBeforeParsing() throws Exception {
        File dir = Files.createTempDirectory("qidu-doctype-test").toFile();
        temporary.add(dir);
        String container = "<?xml version=\"1.0\"?><!DOCTYPE container SYSTEM \"file:///never-read.dtd\">"
                + "<container xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles>"
                + "<rootfile full-path=\"book.opf\"/></rootfiles></container>";
        String opf = "<package xmlns=\"http://www.idpf.org/2007/opf\"><metadata/>"
                + "<manifest><item id=\"c\" href=\"chapter.xhtml\"/></manifest>"
                + "<spine><itemref idref=\"c\"/></spine></package>";
        String chapter = "<?xml version=\"1.0\"?><!DOCTYPE html [<!ELEMENT html ANY>]><html xmlns=\"http://www.w3.org/1999/xhtml\">"
                + "<body><h1>第一章 安全</h1><p>正文。</p></body></html>";
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(new File(dir, "raw")))) {
            entry(zip, "META-INF/container.xml", container);
            entry(zip, "book.opf", opf);
            entry(zip, "chapter.xhtml", chapter);
        }
        Book.build(dir, "safe.epub", null);
        Book book = Book.open(dir);
        try { assertTrue(allText(book).contains("正文。")); }
        finally { book.close(); }
    }

    @Test public void rejectsOtherFormatsAndMalformedFiles() throws Exception {
        for (String name : new String[]{"probe.pdf","renamed.txt","broken.epub"}) {
            try { load(name, "%PDF-1.4\n%%EOF".getBytes(StandardCharsets.UTF_8), null); fail(name); }
            catch(IOException expected) { assertNotNull(expected.getMessage()); }
        }
        try { load("cut.txt",new byte[]{-17,-69,-65,65,-28,-72},null);fail(); }
        catch(java.nio.charset.CharacterCodingException expected) {}
    }

    @Test public void boundariesPreserveTitlesAndSurrogates() throws Exception {
        char[] chars=new char[32763];java.util.Arrays.fill(chars,'雨');
        String input=new String(chars)+"\r\n第80章 海边\r\n"+new String(chars,0,1535)+"🌊\r\nChapter 81";
        Book b=load("boundary.TXT",input.getBytes(StandardCharsets.UTF_8),null);
        try {
            assertEquals(input,allText(b));assertEquals(2,b.toc.size());
            assertEquals(-1,b.find(-1));assertEquals(-1,b.find(b.length));
            assertEquals("第80章 海边",b.toc.get(b.find(input.indexOf('第'))));
        } finally { b.close(); }
    }

    @Test public void longStyledParagraphIsBounded() throws Exception {
        Book b=new Book();b.out=new ByteArrayOutputStream();
        char[] chars=new char[9000];java.util.Arrays.fill(chars,'读');
        ArrayList<Book.Mark> marks=new ArrayList<>();marks.add(new Book.Mark(3070,3078,"em"));
        b.add(new String(chars),0,null,marks);
        assertEquals(3,b.rows.size());assertEquals(9000,b.length);
        assertEquals(3072,b.rows.get(0).marks.get(0).b);
        assertEquals(6,b.rows.get(1).marks.get(0).b);
    }

    private static void entry(ZipOutputStream zip, String name, String contents) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(contents.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
