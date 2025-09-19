package com.dev.publica_in_out;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import javax.naming.InitialContext;
import javax.sql.DataSource;

import org.jbpm.document.Document;
import org.jbpm.document.DocumentCollection;
import org.jbpm.services.api.UserTaskService;
import org.jbpm.services.api.service.ServiceRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.kie.api.task.TaskEvent;
import org.kie.api.task.TaskService;
import org.kie.api.task.TaskLifeCycleEventListener;
import org.kie.api.task.model.OrganizationalEntity;
import org.kie.api.task.model.Status;
import org.kie.api.task.model.Task;
import org.kie.api.task.model.TaskData;
import org.kie.internal.task.api.TaskContext;



import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import javax.naming.InitialContext;
import javax.sql.DataSource;

import org.jbpm.document.Document;
import org.jbpm.document.DocumentCollection;
import org.jbpm.services.api.UserTaskService;
import org.jbpm.services.api.service.ServiceRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.kie.api.task.TaskEvent;
import org.kie.api.task.TaskService;
import org.kie.api.task.TaskLifeCycleEventListener;
import org.kie.api.task.model.OrganizationalEntity;
import org.kie.api.task.model.Status;
import org.kie.api.task.model.Task;
import org.kie.api.task.model.TaskData;
import org.kie.internal.task.api.TaskContext;



public class RegistroTareaListener implements TaskLifeCycleEventListener {

    @Override public void beforeTaskActivatedEvent(TaskEvent event) { }
    @Override public void beforeTaskClaimedEvent(TaskEvent event) { }
    @Override public void beforeTaskSkippedEvent(TaskEvent event) { }
    @Override public void beforeTaskStartedEvent(TaskEvent event) { }
    @Override public void beforeTaskStoppedEvent(TaskEvent event) { }


    @Override
    public void beforeTaskCompletedEvent(TaskEvent event) {
        
            if (event == null || event.getTask() == null) return;
    
            Task task = event.getTask();
            String formName = task.getFormName();
            System.out.println("[DEBUG] beforeTaskCompletedEvent :: formName=" + formName);
    
            if (formName != null && formName.equalsIgnoreCase("Tarea_firma")) {
                long pid = task.getTaskData().getProcessInstanceId();
                long taskId = task.getId();
        
                boolean ok = validarFirmado(task, pid, taskId);
                if (!ok) {
                    // Frenar el completion
                    throw new RuntimeException("Debe firmar el documento antes de completar esta tarea.");
                }
                // Si está firmada, no enviamos documentos
                return;
            }

        try {
            Map<String,Object> vars = task.getTaskData().getTaskOutputVariables();
            if (vars == null || vars.isEmpty()) vars = task.getTaskData().getTaskInputVariables();
            if (vars == null || vars.isEmpty()) {
                System.out.println("[DEBUG] No hay variables para procesar (" + formName + ")");
                return;
            }
    
            System.out.println("[DEBUG] Variables encontradas: " + vars.keySet());
            List<Map<String,Object>> documentos = new ArrayList<>();
    
            for (Map.Entry<String,Object> e : vars.entrySet()) {
                String key = e.getKey();
                Object v = e.getValue();
    
                if (v instanceof org.jbpm.document.Document) {
                    Map<String,Object> docMap = docToMap((org.jbpm.document.Document) v, key);
                    System.out.println("[DEBUG] Documento agregado: " + docMap);
                    documentos.add(docMap);
                } else if (v instanceof org.jbpm.document.DocumentCollection) {
                    org.jbpm.document.DocumentCollection coll = (org.jbpm.document.DocumentCollection) v;
                    Object docsObj = coll.getDocuments();
                    if (docsObj instanceof java.util.Collection<?>) {
                        for (Object d : (java.util.Collection<?>) docsObj) {
                            if (d instanceof org.jbpm.document.Document) {
                                Map<String,Object> docMap = docToMap((org.jbpm.document.Document) d, key);
                                System.out.println("[DEBUG] Documento en colección agregado: " + docMap);
                                documentos.add(docMap);
                            } else {
                                System.out.println("[DEBUG] Objeto dentro de colección que no es Document: " + d);
                            }
                        }
                    } else {
                        System.out.println("[DEBUG] Colección vacía/inesperada para key=" + key);
                    }
                } else {
                    System.out.println("[DEBUG] Variable ignorada key=" + key + " tipo=" + v);
                }
            }
    
            if (documentos.isEmpty()) {
                System.out.println("[DEBUG] No hay documentos para enviar (" + formName + ")");
                return;
            }
    
            System.out.println("[DEBUG] Total documentos recolectados: " + documentos.size());
            enviarDocumentos(documentos, task);
    
        } catch (Exception ex) {
            System.err.println("[DEBUG] Error en beforeTaskCompletedEvent: " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    
    private Map<String, Object> docToMap(org.jbpm.document.Document doc, String key) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uuid",   safe(doc.getIdentifier()));
        m.put("nombre", safe(doc.getName()));
        m.put("size",   doc.getSize());
        m.put("key",    safe(key)); 
        return m;
    }
    
    private void enviarDocumentos(List<Map<String, Object>> documentos, Task task) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("pid", String.valueOf(task.getTaskData().getProcessInstanceId()));
            payload.put("taskId", String.valueOf(task.getId()));
            payload.put("formName", safe(task.getFormName()));
            payload.put("usuario", task.getTaskData().getActualOwner() != null
                    ? task.getTaskData().getActualOwner().getId()
                    : "");
            payload.put("documentos", documentos);
    
            org.json.JSONObject jsonPayload = new org.json.JSONObject(payload);
    
            System.out.println("[DEBUG] Payload final a enviar: " + jsonPayload.toString());
    
            PeticionHTTP.ejecuta(AppConfig.API_URL, jsonPayload)
                .whenComplete((resp, err) -> {
                    if (err != null) {
                        System.err.println("[DEBUG] Error al ejecutar PeticionHTTP: " + err.getMessage());
                        err.printStackTrace();
                    } else {
                        System.out.println("[DEBUG] Respuesta del servidor: " + resp);
                    }
                });
        } catch (Exception ex) {
            System.err.println("[DEBUG] Excepción en enviarDocumentos: " + ex.getMessage());
            ex.printStackTrace();
        }
    }
    
    private String safe(String s) {
        return (s == null) ? "" : s;
    }



    private boolean validarFirmado(Task task, long processInstanceId, long taskId) {
        InitialContext ctx = null;
        Connection conn = null;
        PreparedStatement ps = null;
        PreparedStatement psCount = null;
        ResultSet rs = null;
        ResultSet rsCount = null;
    
        String now = java.time.LocalDateTime.now().toString();
        String tag = "[firmas][debug] ";
    
        try {
            System.out.println(tag + now + " Iniciando validarFirmado()");
            System.out.println(tag + "processInstanceId=" + processInstanceId + ", taskId=" + taskId);
    
            ctx = new InitialContext();
            System.out.println(tag + "Obteniendo DataSource: " + AppConfig.DATASOURCE_NAME);
            DataSource ds = (DataSource) ctx.lookup(AppConfig.DATASOURCE_NAME);
            conn = ds.getConnection();
    
            if (conn == null || conn.isClosed()) {
                System.err.println("[firmas] No se pudo obtener conexión a la base de datos");
                return false;
            }
            System.out.println(tag + "Conexión OK. AutoCommit=" + conn.getAutoCommit());
    
            String sql = "SELECT 1 FROM " + AppConfig.SCHEMA + ".firmasdigitales " +
                         "WHERE processinstanceid = ? AND taskid = ? LIMIT 1";
            System.out.println(tag + "SQL preparado: " + sql);
            System.out.println(tag + "Parámetros -> processinstanceid=" + processInstanceId +
                               ", taskid=" + taskId);
    
            ps = conn.prepareStatement(sql);
            // IMPORTANTE: si las columnas son TEXT/VARCHAR, usa setString
            ps.setString(1, String.valueOf(processInstanceId));
            ps.setString(2, String.valueOf(taskId));
    
            long t0 = System.nanoTime();
            rs = ps.executeQuery();
            long t1 = System.nanoTime();
            System.out.println(tag + "Query ejecutado en " + ((t1 - t0) / 1_000_000.0) + " ms");
    
            boolean firmado = rs.next();
            System.out.println(tag + "¿Firmado encontrado? " + firmado);
    
            if (!firmado) {
                String countSql = "SELECT COUNT(*) FROM " + AppConfig.SCHEMA + ".firmasdigitales " +
                                  "WHERE processinstanceid = ?";
                psCount = conn.prepareStatement(countSql);
                psCount.setString(1, String.valueOf(processInstanceId));
                rsCount = psCount.executeQuery();
                int totalPorProceso = -1;
                if (rsCount.next()) totalPorProceso = rsCount.getInt(1);
                System.out.println(tag + "Firmas para processInstanceId=" + processInstanceId +
                                   ": " + totalPorProceso + " (taskId filtrado=" + taskId + ")");
            }
    
            Status st = task != null && task.getTaskData() != null ? task.getTaskData().getStatus() : null;
            String owner = (task != null && task.getTaskData() != null && task.getTaskData().getActualOwner() != null)
                    ? task.getTaskData().getActualOwner().getId()
                    : null;
            System.out.println(tag + "Estado de la tarea: " + st + ", owner=" + owner);
    
            if (firmado && st == Status.Reserved) {
                if (owner != null && !owner.trim().isEmpty()) {
                    try {
                        System.out.println(tag + "Intentando start(taskId=" + taskId + ", owner=" + owner + ")");
                        UserTaskService userTaskService =
                                (UserTaskService) ServiceRegistry.get().service("UserTaskService");
                        if (userTaskService != null) {
                            userTaskService.start(taskId, owner);
                            System.out.println(tag + "Start() OK");
                        } else {
                            System.err.println("[firmas] UserTaskService no disponible vía ServiceRegistry");
                        }
                    } catch (Exception ex) {
                        System.err.println("[firmas] No se pudo iniciar la tarea Reserved: " + ex.getMessage());
                    }
                } else {
                    System.err.println("[firmas] Owner no disponible para iniciar la tarea Reserved");
                }
            }
    
            System.out.println(tag + "Devolviendo: " + firmado);
            return firmado;
    
        } catch (Exception e) {
            System.err.println("[firmas] Error en validación de firmas: " + e.getMessage());
            e.printStackTrace(System.err);
            return false;
    
        } finally {
            try { if (rsCount != null) rsCount.close(); } catch (Exception ignore) {}
            try { if (psCount != null) psCount.close(); } catch (Exception ignore) {}
            try { if (rs != null) rs.close(); } catch (Exception ignore) {}
            try { if (ps != null) ps.close(); } catch (Exception ignore) {}
            try { if (conn != null) conn.close(); } catch (Exception ignore) {}
            try { if (ctx != null) ctx.close(); } catch (Exception ignore) {}
            System.out.println(tag + "Recursos cerrados.");
        }
    }

    @Override public void beforeTaskFailedEvent(TaskEvent event) { }
    @Override public void beforeTaskAddedEvent(TaskEvent event) { }
    @Override public void beforeTaskExitedEvent(TaskEvent event) { }
    @Override public void beforeTaskReleasedEvent(TaskEvent event) { }
    @Override public void beforeTaskResumedEvent(TaskEvent event) { }
    @Override public void beforeTaskSuspendedEvent(TaskEvent event) { }
    @Override public void beforeTaskForwardedEvent(TaskEvent event) { }
    @Override public void beforeTaskDelegatedEvent(TaskEvent event) { }
    @Override public void beforeTaskNominatedEvent(TaskEvent event) { }
    @Override public void afterTaskActivatedEvent(TaskEvent event) { }
    @Override public void afterTaskClaimedEvent(TaskEvent event) { }
    @Override public void afterTaskSkippedEvent(TaskEvent event) { }
    @Override public void afterTaskStartedEvent(TaskEvent event)  { }
    @Override public void afterTaskStoppedEvent(TaskEvent event) { }
    @Override public void afterTaskCompletedEvent(TaskEvent event) {
        System.out.println("[DEBUG] aferTaskCompletedEvent :: formName=");
        
    }
    @Override public void afterTaskFailedEvent(TaskEvent event) { }
    @Override public void afterTaskAddedEvent(TaskEvent event) { }
    @Override public void afterTaskExitedEvent(TaskEvent event) { }
    @Override public void afterTaskReleasedEvent(TaskEvent event) { }
    @Override public void afterTaskResumedEvent(TaskEvent event) { }
    @Override public void afterTaskSuspendedEvent(TaskEvent event) { }
    @Override public void afterTaskForwardedEvent(TaskEvent event) { }
    @Override public void afterTaskDelegatedEvent(TaskEvent event) { }
    @Override public void afterTaskNominatedEvent(TaskEvent event) { }
    
    
}