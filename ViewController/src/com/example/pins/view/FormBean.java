package com.example.pins.view;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;
import javax.faces.application.FacesMessage;
import javax.faces.context.FacesContext;
import javax.faces.event.ValueChangeEvent;
import org.apache.myfaces.trinidad.model.UploadedFile;

/**
 * Page-flow scoped holder for the input fields of one task flow. Fields are read by the methodAction bindings in the
 * page definitions as #{pageFlowScope.form.values['fieldName']}. Also receives uploaded files for the document upload.
 */
public class FormBean implements Serializable {
    private static final long serialVersionUID = 1L;
    public static final int MAX_UPLOAD_BYTES = 1024 * 1024;

    private final Map<String, Object> values = new HashMap<String, Object>();

    public Map<String, Object> getValues() { return values; }

    /** valueChangeListener of af:inputFile: stores the bytes, name and type for the uploadDocument method action. */
    public void fileUploaded(ValueChangeEvent event) {
        Object v = event.getNewValue();
        if (!(v instanceof UploadedFile)) { return; }
        UploadedFile f = (UploadedFile) v;
        try {
            InputStream in = f.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_UPLOAD_BYTES) { values.remove("data"); message("The file is larger than 1 MB."); return; }
                    out.write(buf, 0, n);
                }
                values.put("data", out.toByteArray());
                values.put("fileName", f.getFilename());
                values.put("contentType", f.getContentType());
            } finally { in.close(); }
        } catch (IOException e) {
            values.remove("data");
            message("The file could not be read.");
        }
    }

    private static void message(String m) { FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, m, null)); }
}
