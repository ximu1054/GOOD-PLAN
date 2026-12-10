package com.kuajing.backend.assistant.rag;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * 对应 add-case-grounded-plan-flow design 第 1 节「案例语料与案例库」：
 * 案例由 classpath rag-cases/cases.json 构造为 case-<id> 文档（metadata type=case）、一条案例一篇不切块；
 * 案例指纹未变不重复 embedding/add、变化才重灌；重启从文件 load 不重复 embedding；灌注不写业务表。
 * 纯 Mockito 单测（同 KnowledgeBaseServiceTest 先例），mock SimpleVectorStore，不出网、不触库。
 * 「无密钥不灌注」由 bean 门控保证（见 T2 RagConfig），非本层内部状态。
 */
class CaseLibraryServiceTest {

    private final SimpleVectorStore caseVectorStore = mock(SimpleVectorStore.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ForbiddenOutputGuard guard = new ForbiddenOutputGuard();

    @TempDir
    Path tempDir;

    private File vectorFile() {
        return tempDir.resolve("assistant-case-store.json").toFile();
    }

    private CaseLibraryService newService() {
        return new CaseLibraryService(caseVectorStore, vectorFile());
    }

    /** 读 classpath 语料，作为「一条案例一篇」的数量与 id 对照真源。 */
    private JsonNode corpus() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/rag-cases/cases.json")) {
            assertThat(in).as("classpath 语料 rag-cases/cases.json 必须存在").isNotNull();
            return mapper.readTree(in);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void buildsOneDocumentPerCaseFromClasspathWithoutSplitting() throws Exception {
        JsonNode cases = corpus();

        newService().ensureCasesFresh();

        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(caseVectorStore).add(captor.capture());
        List<Document> documents = captor.getValue();

        // 初版 6–8 条；一条案例一篇，不切块 → 文档数 == 语料条数
        assertThat(cases.size()).isBetween(6, 8);
        assertThat(documents).hasSize(cases.size());
        for (JsonNode oneCase : cases) {
            String id = "case-" + oneCase.path("id").asText();
            assertThat(documents).anySatisfy(doc -> {
                assertThat(doc.getId()).isEqualTo(id);
                assertThat(doc.getMetadata()).containsEntry("type", "case");
                assertThat(doc.getText())
                        .contains(oneCase.path("title").asText())
                        .contains(oneCase.path("miniAction").asText())
                        .contains(oneCase.path("anchor").asText());
            });
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void caseWordingPassesDisplayBanAudit() {
        newService().ensureCasesFresh();

        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(caseVectorStore).add(captor.capture());
        // 案例直接进 prompt 且可能被模型引用，措辞按展示禁令审计：无禁词 / 无 streak 数字（共用护栏常量）
        for (Document doc : captor.getValue()) {
            assertThat(guard.isClean(doc.getText()))
                    .as("案例 %s 措辞须过展示禁令", doc.getId()).isTrue();
        }
    }

    @Test
    void ingestNeverTouchesBusinessCollaborators() {
        newService().ensureCasesFresh();

        // 只读：本服务只与案例向量库交互（add + save），构造器不含任何业务仓储/服务 → 结构上无法写业务表
        verify(caseVectorStore).add(any());
        verify(caseVectorStore).save(vectorFile());
        verifyNoMoreInteractions(caseVectorStore);
    }

    @Test
    void sameFingerprintDoesNotReIngest() {
        CaseLibraryService service = newService();

        service.ensureCasesFresh();
        service.ensureCasesFresh();

        verify(caseVectorStore, times(1)).add(any());
    }

    @Test
    void changedFingerprintReIngests() throws Exception {
        newService().ensureCasesFresh();
        verify(caseVectorStore, times(1)).add(any());

        // 模拟语料/版本变化：旁文件指纹与当前语料指纹不一致（等价于 cases.json 内容或版本常量变更）
        File vectorFile = vectorFile();
        Files.createFile(vectorFile.toPath());
        Files.writeString(new File(vectorFile.getPath() + ".fingerprint").toPath(),
                "stale-fingerprint", StandardCharsets.UTF_8);
        newService().ensureCasesFresh();

        verify(caseVectorStore, times(2)).add(any());
    }

    @Test
    void restartWithPersistedFingerprintLoadsInsteadOfReEmbedding() throws Exception {
        newService().ensureCasesFresh();
        verify(caseVectorStore, times(1)).add(any());

        // 模拟重启：向量文件已落盘，全新实例复用同一份文件与指纹 → load 而非重灌
        File vectorFile = vectorFile();
        Files.createFile(vectorFile.toPath());
        CaseLibraryService restarted = newService();
        restarted.ensureCasesFresh();

        verify(caseVectorStore).load(vectorFile);
        verify(caseVectorStore, times(1)).add(any());
    }

    @Test
    void reIngestPersistsVectorFileAndFingerprint() {
        newService().ensureCasesFresh();

        verify(caseVectorStore).save(vectorFile());
        assertThat(new File(vectorFile().getPath() + ".fingerprint")).exists();
    }
}