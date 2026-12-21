package com.dossier.api.service.ent.billing;

import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Generates the small, server-owned contract summary required by X6.4. No uploaded document is involved. */
@Service
public class ContractSummaryPdf {

    private final OrgBillingReadService billing;

    public ContractSummaryPdf(OrgBillingReadService billing) {
        this.billing = billing;
    }

    @Transactional(readOnly = true)
    public byte[] generate(OrgMembership me) {
        OrgBillingReadService.Billing page = billing.billing(me);
        OrgBillingReadService.ContractSummary contract = page.contract();
        if (contract == null) throw new OrgNotFoundException();
        List<String> lines = new ArrayList<>();
        lines.add("KIWIPLY CONTRACT SUMMARY");
        lines.add("Organization: " + page.orgName());
        lines.add("Contract: " + value(contract.name()));
        lines.add("Reference: " + value(contract.reference()));
        lines.add("Status: " + value(contract.status()));
        lines.add("Starts: " + value(contract.startsAt()));
        lines.add("Ends: " + (contract.endsAt() == null ? "No end date" : contract.endsAt()));
        lines.add("Billing interval: " + value(contract.billingInterval()));
        lines.add("Generated: " + Instant.now());
        return render(lines);
    }

    static byte[] render(List<String> lines) {
        String stream = content(lines);
        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);
        object(pdf, offsets, "<< /Type /Catalog /Pages 2 0 R >>");
        object(pdf, offsets, "<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
        object(pdf, offsets, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>");
        object(pdf, offsets, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
        offsets.add(pdf.length());
        byte[] streamBytes = stream.getBytes(StandardCharsets.ISO_8859_1);
        pdf.append("5 0 obj\n<< /Length ").append(streamBytes.length).append(" >>\nstream\n").append(stream).append("endstream\nendobj\n");
        int xref = pdf.length();
        pdf.append("xref\n0 6\n0000000000 65535 f \n");
        for (int i = 1; i < offsets.size(); i++) pdf.append(String.format("%010d 00000 n \n", offsets.get(i)));
        pdf.append("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        return pdf.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void object(StringBuilder pdf, List<Integer> offsets, String body) {
        int number = offsets.size();
        offsets.add(pdf.length());
        pdf.append(number).append(" 0 obj\n").append(body).append("\nendobj\n");
    }

    private static String content(List<String> lines) {
        StringBuilder out = new StringBuilder("BT\n/F1 16 Tf\n50 750 Td\n");
        boolean first = true;
        for (String line : lines) {
            if (!first) out.append("0 -22 Td\n");
            out.append('(').append(escape(line)).append(") Tj\n");
            first = false;
        }
        return out.append("ET\n").toString();
    }

    private static String escape(String value) {
        StringBuilder out = new StringBuilder();
        String text = value == null ? "" : value;
        for (char c : text.toCharArray()) {
            if (c == '\\' || c == '(' || c == ')') out.append('\\');
            out.append(c >= 32 && c <= 126 ? c : '?');
        }
        return out.toString();
    }

    private static String value(Object value) {
        return value == null ? "-" : value.toString();
    }
}
