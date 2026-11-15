package de.marcschuler.onyxserver;

import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.*;
import com.github.javaparser.ast.comments.JavadocComment;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.javadoc.Javadoc;
import com.github.javaparser.javadoc.JavadocBlockTag;
import com.github.javaparser.javadoc.description.JavadocDescription;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;
import com.github.javaparser.utils.SourceRoot;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
public class MessageToMarkdownConverterTest {

    private static final String packageName = "src/main/java/de/marcschuler/onyxserver/webclient/messages";

    @Test
    void generateMessageMarkdown() throws IOException {
        var md = new StringBuffer();

        try (Stream<Path> paths = Files.walk(Path.of(packageName))) {
            List<Path> javaFiles = paths
                    .filter(p -> p.toString().endsWith(".java"))
                    .toList();
            log.info("Found {} java files", javaFiles.size());

            for (var file : javaFiles) {
                var result = inspect(file);
                if (result==null)
                    continue;
                md.append("## ").append(file.getParent().getFileName().toString()).append("\n");
                md.append("### ").append(result.classname).append("\n\n");
                md.append("#### Description\n\n");
                md.append(result.javadoc).append("\n\n");

                md.append("#### Fields\n\n");
                md.append("|Name|Type|Description|\n");
                md.append("|----|----|-----------|\n");
                for (var field : result.fields) {
                    md.append("|").append(field.fieldname)
                            .append("|").append(field.type).append(field.nullable?"(nullable)":"")
                            .append("|").append(field.description)
                            .append("|\n");
                }
            }
        }
        Files.writeString(Path.of("target/messages.md"), md.toString());
    }

    public static RecordInfo inspect(Path javaFile) throws IOException {
        // Symbol solver setup (optional here, but useful if you later want to
        // resolve annotation types / fully qualified names instead of raw source names).
        CombinedTypeSolver typeSolver = new CombinedTypeSolver();
        typeSolver.add(new ReflectionTypeSolver());
        StaticJavaParser.getConfiguration().setSymbolResolver(new JavaSymbolSolver(typeSolver));
        StaticJavaParser.getConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_25);

        CompilationUnit cu = StaticJavaParser.parse(javaFile);

        Optional<RecordDeclaration> recordDecl = cu.getTypes().stream()
                .filter(TypeDeclaration::isRecordDeclaration)
                .map(t -> (RecordDeclaration) t)
                .findFirst();

        if (recordDecl.isEmpty()) {
            return null;
        }

        RecordDeclaration record = recordDecl.get();

        String javadoc = record.getJavadocComment()
                .map(JavadocComment::parse)
                .map(Javadoc::toText) //TODO to markdown
                .orElse(null);

        var fields = new ArrayList<RecordField>();
        for (Parameter param : record.getParameters()) {
            List<String> annotations = new ArrayList<>();
            for (AnnotationExpr ann : param.getAnnotations()) {
                annotations.add(ann.toString());
            }
            fields.add(new RecordField(
                    param.getNameAsString(),
                    param.getTypeAsString(),
                    record.getJavadoc()
                                    .stream().flatMap(c -> c.getBlockTags().stream())
                            .filter(jd -> jd.getType() == JavadocBlockTag.Type.PARAM)
                            .filter(jd -> jd.getName().orElse("").equals(param.getNameAsString()))
                            .map(JavadocBlockTag::getContent)
                            .findFirst()
                            .map(JavadocDescription::toText).orElse("-"),
                    annotations.contains("NotNull")
            ));
        }

        return new RecordInfo(record.getNameAsString(), javadoc, fields);
    }

    record RecordInfo(String classname, String javadoc, List<RecordField> fields) {
    }

    record RecordField(String fieldname, String type, String description, boolean nullable) {
    }
}
