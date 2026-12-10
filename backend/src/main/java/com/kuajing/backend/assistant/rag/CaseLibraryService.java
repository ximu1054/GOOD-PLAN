package com.kuajing.backend.assistant.rag;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SimpleVectorStore;

/**
 * 案例知识库灌注，对应 add-case-grounded-plan-flow design 第 1 节。
 * 语料＝自制计划案例（classpath rag-cases/cases.json），一条案例一篇 Document（id case-<id>、metadata type=case），不切块。
 * 存入独立案例向量库（与事实库分离，检索配额互不挤占）；全程不触业务表（构造器无任何业务仓储/服务依赖）。
 * 刷新由案例指纹（语料内容 + 版本常量）驱动：未变不重复 embedding/add，变化才重灌；重启从文件 load。
 * 措辞受展示禁令约束（案例可能被模型引用对外），由 CaseLibraryServiceTest 用 ForbiddenOutputGuard 审计。
 * 无密钥不灌注由 RagConfig bean 门控保证（同 KnowledgeBaseService 先例）。
 */
public class CaseLibraryService {

    /** 语料版本常量：措辞修订但 JSON 串接意外未变时，仍可手动 bump 触发重灌。 */
    private static final String CORPUS_VERSION = "v1";
    private static final String CORPUS_RESOURCE = "/rag-cases/cases.json";

    private final SimpleVectorStore caseVectorStore;
    private final File vectorFile;
    private final File fingerprintFile;
    /** classpath 语料原文（静态资源，构造时读一次），指纹与文档都由它派生。 */
    private final String corpusJson;
    private final JsonNode cases;

    /** 上次灌注时的案例指纹；构造时从旁文件恢复，用于「重启不重复 embedding」。 */
    private String lastFingerprint;

    public CaseLibraryService(SimpleVectorStore caseVectorStore, File vectorFile) {
        this.caseVectorStore = caseVectorStore;
        this.vectorFile = vectorFile;
        this.fingerprintFile = new File(vectorFile.getPath() + ".fingerprint");
        this.corpusJson = readCorpus();
        try {
            this.cases = new ObjectMapper().readTree(corpusJson);
        } catch (IOException e) {
            throw new IllegalStateException("案例语料解析失败", e);
        }
        loadPersisted();
    }

    private String readCorpus() {
        try (InputStream in = CaseLibraryService.class.getResourceAsStream(CORPUS_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("案例语料缺失：" + CORPUS_RESOURCE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * 重启时从文件恢复向量与指纹（同 KnowledgeBaseService 口径）：
     * 向量文件缺失或 load/read 抛异常时指纹置空，强制下次重灌——启动不因缓存问题崩溃，也不因陈旧指纹静默跳过。
     */
    private void loadPersisted() {
        if (!vectorFile.exists()) {
            lastFingerprint = null;
            return;
        }
        try {
            caseVectorStore.load(vectorFile);
            if (fingerprintFile.exists()) {
                lastFingerprint = read(fingerprintFile);
            }
        } catch (RuntimeException e) {
            lastFingerprint = null;
        }
    }

    /** 案例指纹＝版本常量 + 语料原文串接；与上次一致则跳过，变化才重建文档、add 并持久化。 */
    public void ensureCasesFresh() {
        String fingerprint = CORPUS_VERSION + "|" + corpusJson;
        if (fingerprint.equals(lastFingerprint)) {
            return;
        }
        caseVectorStore.add(buildDocuments());
        ensureParentDir();
        caseVectorStore.save(vectorFile);
        write(fingerprintFile, fingerprint);
        lastFingerprint = fingerprint;
    }

    /** 一条案例一篇，不切块；文本含案例全部字段，供草案 prompt 引用。 */
    private List<Document> buildDocuments() {
        List<Document> documents = new ArrayList<>();
        for (JsonNode oneCase : cases) {
            String text = "案例『" + oneCase.path("title").asText() + "』（目标类型："
                    + oneCase.path("goalType").asText() + "）：最小动作『"
                    + oneCase.path("miniAction").asText() + "』，锚点『"
                    + oneCase.path("anchor").asText() + "』，节奏："
                    + oneCase.path("cadence").asText() + "。为什么有效："
                    + oneCase.path("why").asText() + "。";
            documents.add(new Document("case-" + oneCase.path("id").asText(), text,
                    Map.of("type", "case")));
        }
        return documents;
    }

    private void ensureParentDir() {
        File parent = vectorFile.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
    }

    private String read(File file) {
        try {
            return Files.readString(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void write(File file, String content) {
        try {
            Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}