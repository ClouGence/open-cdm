import com.intellij.openapi.application.ApplicationManager
import com.intellij.formatting.service.FormattingServiceUtil
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

// Executed through IDEA's built-in ideScript entry point, never as a Gradle script.
// The bootstrap in idea_imports.gradle compiles this file with a bridge classloader
// (the ideScript engine cannot resolve the Java plugin PSI classes on its own) and
// hands over the request path via the script binding; the request and the results
// use plain text because the engine also cannot resolve groovy-json.

def requestPath = Path.of(binding.getVariable('requestPath') as String)
def requestSettings = [:]
def requestFiles = []
for (String line : Files.readAllLines(requestPath)) {
    if (line.startsWith('files=')) {
        continue
    }
    if (line.startsWith('repoRoot=')) {
        requestSettings.repoRoot = line.substring('repoRoot='.length())
    } else if (line.startsWith('resultDir=')) {
        requestSettings.resultDir = line.substring('resultDir='.length())
    } else if (!line.isBlank()) {
        requestFiles.add(line)
    }
}
def repoRoot = Path.of(requestSettings.repoRoot)
def resultDir = Path.of(requestSettings.resultDir)

def ok
def errorMessage
def projectPath
def optimizerNames = new LinkedHashSet<String>()
def contents = []
try {
    // Accept both an IDEA project that contains the repo and a project nested inside it
    // (e.g. the backend Gradle project); per-file checks below still require source content.
    def projects = ProjectManager.getInstance().openProjects.findAll { project ->
        if (project.isDisposed() || project.basePath == null) {
            return false
        }
        def basePath = Path.of(project.basePath)
        return repoRoot.startsWith(basePath) || basePath.startsWith(repoRoot)
    }.sort { project -> -project.basePath.length() }
    if (projects.isEmpty()) {
        throw new IllegalStateException("Open the IDEA project containing ${repoRoot} first.")
    }
    def project = projects.first()
    def application = ApplicationManager.getApplication()
    application.invokeAndWait {
        application.runWriteAction {
            if (DumbService.isDumb(project)) {
                throw new IllegalStateException('IDEA is indexing; retry when indexing finishes.')
            }
            def documents = FileDocumentManager.getInstance()
            def psiDocuments = PsiDocumentManager.getInstance(project)
            def psiManager = PsiManager.getInstance(project)
            def index = ProjectFileIndex.getInstance(project)
            contents = requestFiles.collect { entry ->
                def path = repoRoot.resolve(entry)
                def virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)
                if (virtualFile == null || !index.isInSourceContent(virtualFile)) {
                    throw new IllegalStateException("Not an IDEA project source file: ${entry}")
                }
                def document = documents.getDocument(virtualFile)
                if (document == null || documents.isDocumentUnsaved(document)) {
                    throw new IllegalStateException("Save the editor buffer first: ${entry}")
                }
                def diskText = Files.readString(path)
                if (document.text != diskText.replace('\r\n', '\n')) {
                    throw new IllegalStateException("IDEA has different file contents; synchronize and retry: ${entry}")
                }
                psiDocuments.commitDocument(document)
                def original = psiManager.findFile(virtualFile)
                if (!(original instanceof PsiJavaFile)) {
                    throw new IllegalStateException("Not a Java PSI file: ${entry}")
                }
                // Copies retain their original file, so native code style and resolution apply.
                // Optimize Imports only changes the nonphysical copy, including in --check mode.
                def copy = original.copy() as PsiJavaFile
                // Follow OptimizeImportsProcessor's service dispatch, including plugin overrides.
                // IDEA 2026.2 gates supports() on the underlying virtual file, which a preview
                // copy does not have, so support is decided on the original roots and the
                // paired copy roots are optimized.
                def service = FormattingServiceUtil.findImportsOptimizingService(original)
                def originalRoots = original.viewProvider.allFiles
                def copyRoots = copy.viewProvider.allFiles
                def operations = []
                service.getImportOptimizers(original).each { optimizer ->
                    if (!originalRoots.any { optimizer.supports(it) }) {
                        return
                    }
                    optimizerNames.add(optimizer.class.name)
                    originalRoots.eachWithIndex { root, rootIndex ->
                        if (optimizer.supports(root)) {
                            operations.add(optimizer.processFile(copyRoots[rootIndex]))
                        }
                    }
                }
                operations.each { it.run() }
                def optimized = copy.text
                if (diskText.contains('\r\n')) {
                    optimized = optimized.replace('\n', '\r\n')
                }
                [path: entry, optimizedText: optimized]
            }
            projectPath = project.basePath
        }
    }
    ok = true
} catch (Throwable error) {
    ok = false
    errorMessage = "${error.class.simpleName}: ${error.message}"
}

// The launcher may return before execution finishes; publish a complete result atomically.
if (ok) {
    def metaLines = ['projectPath=' + projectPath, 'optimizers=' + optimizerNames.join(',')]
    Files.write(resultDir.resolve('meta.txt'), metaLines, StandardCharsets.UTF_8)
    contents.eachWithIndex { entry, index ->
        Files.writeString(resultDir.resolve(index.toString() + '.opt'), entry.optimizedText)
    }
}

def pendingStatus = resultDir.resolve('status.pending')
Files.writeString(pendingStatus, ok ? 'ok' : 'error\n' + errorMessage)
Files.move(pendingStatus, resultDir.resolve('status'), StandardCopyOption.ATOMIC_MOVE)
