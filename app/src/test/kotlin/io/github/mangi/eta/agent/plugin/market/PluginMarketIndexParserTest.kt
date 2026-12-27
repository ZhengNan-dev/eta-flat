package io.github.mangi.eta.agent.plugin.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginMarketIndexParserTest {

    private val source = PluginMarketSource(
        id = "test",
        name = "Test Market",
        url = "https://example.com/index.json",
    )

    @Test
    fun parsesDshFormat1Index() {
        // 结构与实测的 DSH Market Pro / DSHFind 索引一致。
        val raw = """
        {
          "format": 1,
          "title": {"zh": "测试市场", "en": "Test"},
          "metadata": {
            "categories": {
              "agent": {"title": {"zh": "Agent 增强", "en": "Agent"}},
              "ui": {"title": {"zh": "面板增强", "en": "UI"}}
            }
          },
          "plugins": [
            {
              "name": "@scope/dsh-foo",
              "title": {"zh": "Foo 插件", "en": "Foo"},
              "description": {"zh": "中文描述", "en": "desc"},
              "author": "alice",
              "homepage": "https://example.com/foo",
              "repository": {"url": "https://github.com/alice/dsh-foo", "directory": "packages/foo"},
              "metadata": {"category": "agent", "keywords": ["工具"], "sortKeys": {"stars": 1234}},
              "versions": [
                {"version": "1.0.0", "publishTimestamp": 100, "source": {"type": "npm"}},
                {"version": "1.1.0", "publishTimestamp": 200, "source": {"type": "npm"}}
              ]
            },
            {
              "name": "dsh-bar",
              "title": "Bar",
              "description": "bar desc",
              "author": "bob",
              "repository": {"url": "https://github.com/bob/mono"},
              "metadata": {"category": "ui", "sortKeys": {"stars": 5}},
              "versions": [
                {"version": "0.2.0", "publishTimestamp": 300,
                 "source": {"type": "git", "url": "https://github.com/bob/mono", "commit": "abc123", "path": "plugins/bar"}}
              ]
            }
          ]
        }
        """.trimIndent()

        val index = PluginMarketIndexParser.parse(raw, source)

        assertEquals("测试市场", index.title)
        assertEquals(listOf("Agent 增强", "面板增强"), index.categories.map { it.title })
        assertEquals(2, index.entries.size)

        val foo = index.entries[0]
        assertEquals("@scope/dsh-foo", foo.name)
        assertEquals("Foo 插件", foo.title)
        assertEquals("中文描述", foo.description)
        assertEquals("1.1.0", foo.version)
        assertEquals("Agent 增强", foo.category)
        assertEquals(1234L, foo.stars)
        assertEquals(
            "https://registry.npmjs.org/@scope/dsh-foo/-/dsh-foo-1.1.0.tgz",
            PluginMarketIndexParser.resolveDownloadUrl(foo),
        )

        val bar = index.entries[1]
        assertEquals("git", bar.sourceType)
        assertEquals("plugins/bar", bar.sourcePath)
        assertEquals(
            "https://codeload.github.com/bob/mono/tar.gz/abc123",
            PluginMarketIndexParser.resolveDownloadUrl(bar),
        )
    }

    @Test
    fun parsesGenericIndexVariants() {
        val raw = """
        {"items": [
          {"id": "com.eta.demo", "displayName": "Demo", "summary": "s",
           "author": {"name": "carol"}, "version": "2.0.0", "category": "tools",
           "tags": ["a"], "downloadUrl": "https://example.com/demo.etaplugin"},
          {"name": "plain", "url": "https://example.com/plain.tgz", "version": "0.1.0"},
          {"name": "no-download", "homepage": "https://example.com/only-page"}
        ]}
        """.trimIndent()

        val index = PluginMarketIndexParser.parse(raw, source)

        assertEquals(3, index.entries.size)
        val demo = index.entries[0]
        assertEquals("Demo", demo.title)
        assertEquals("carol", demo.author)
        assertEquals("https://example.com/demo.etaplugin", PluginMarketIndexParser.resolveDownloadUrl(demo))
        assertEquals(
            "https://example.com/plain.tgz",
            PluginMarketIndexParser.resolveDownloadUrl(index.entries[1]),
        )
        // 无直链、无版本号拼不出 npm 地址时明确返回 null，不假装可安装。
        assertNull(PluginMarketIndexParser.resolveDownloadUrl(index.entries[2]))
    }

    @Test
    fun parsesRootArrayIndex() {
        val index = PluginMarketIndexParser.parse(
            """[{"name": "dsh-x", "version": "0.0.1"}]""",
            source,
        )
        assertEquals(1, index.entries.size)
        assertTrue(index.entries[0].title == "dsh-x")
        assertEquals(
            "https://registry.npmjs.org/dsh-x/-/dsh-x-0.0.1.tgz",
            PluginMarketIndexParser.resolveDownloadUrl(index.entries[0]),
        )
    }
}
