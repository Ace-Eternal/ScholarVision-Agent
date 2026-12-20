package com.scholarvision.service;

final class ReportPrompt {
    private ReportPrompt() {}

    static String build(String transcript, String paper, String question) {
        return """
                你是学术报告分析助手。仅依据以下演讲和论文，用中文纯文本回答问题。
                区分演讲与论文的证据，涉及计算时列出依据和过程。
                如果材料有矛盾，分别说明原文数据。材料不足时明确说明无法确定。

                【演讲转写】
                %s

                【论文全文】
                %s

                【用户问题】
                %s""".formatted(transcript, paper, question);
    }
}
