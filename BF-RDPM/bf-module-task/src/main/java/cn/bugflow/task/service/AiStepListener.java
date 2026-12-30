package cn.bugflow.task.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * AI 执行器通用的步骤回调与编辑文件收集器。
 * AutoFixService / ChatService 用它把执行阶段实时推送到前端进度抽屉，
 * 并由各执行器上报 AI 直接编辑过的文件路径（用于「取消修改」还原）。
 */
public class AiStepListener implements Consumer<String> {

    private final Consumer<String> onStep;
    private final Set<String> edited = new LinkedHashSet<>();

    public AiStepListener(Consumer<String> onStep) {
        this.onStep = onStep;
    }

    @Override
    public void accept(String step) {
        if (onStep != null && step != null && !step.isBlank()) {
            onStep.accept(step);
        }
    }

    public void edited(String path) {
        if (path != null && !path.isBlank()) {
            edited.add(path);
        }
    }

    public List<String> editedFiles() {
        return new ArrayList<>(edited);
    }
}
