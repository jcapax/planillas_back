package com.sucre.surena.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.sucre.surena.dto.DescuentoMatrizDTO;
import com.sucre.surena.entity.Empresa;
import com.sucre.surena.entity.Planilla;
import com.sucre.surena.entity.PlanillaDetalle;
import com.sucre.surena.repository.PlanillaDetalleRepository;
import com.sucre.surena.repository.PlanillaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PlanillaPdfService {

    private static final float CM = 28.3464567f;
    private static final float PAGE_WIDTH = 21f * CM;
    private static final float PAGE_HEIGHT = 33f * CM;
    private static final float MARGIN = 0.4f * CM;
    private static final float MARGEN_IZQ = MARGIN + 3f / 10f * CM;
    private static final float ANCHO_UTIL = PAGE_HEIGHT - MARGEN_IZQ - MARGIN;

    private static final float TAM_CUERPO = 5.5f;
    private static final float TAM_CABECERA = 5.5f;
    private static final float PADDING_CELDA = 3f;
    private static final float PADDING_CABECERA = 1.5f;
    private static final float BORDE = 0.4f;
    private static final float ALTO_FILA = 1f * CM;
    private static final float ALTO_FILA_DESCUENTOS = 0.5f * CM;
    private static final float ANCHO_MIN_NRO = 16f;
    private static final float ANCHO_MIN_FIRMA = 55f;
    private static final int COL_TOTAL_INICIO = 15;

    private static final String[] MESES = {"ENERO", "FEBRERO", "MARZO", "ABRIL", "MAYO", "JUNIO",
            "JULIO", "AGOSTO", "SEPTIEMBRE", "OCTUBRE", "NOVIEMBRE", "DICIEMBRE"};

    private static final String[] COLUMNAS = {
            "Nº", "Tipo Doc.", "Nº Documento", "Ext.", "NUA/CUA",
            "Apellido Paterno", "Apellido Materno", "Nombre 1 / Otros", "País",
            "F. Nacimiento", "Sexo", "Jubilado", "Cargo", "F. Ingreso", "Horas",
            "Haber Básico", "Bono Antig.", "Otros Bonos", "Total Ganado",
            "Aportes AFP", "Otros Desc.", "Total Desc.", "Líquido", "Firma"
    };

    /**
     * Columnas de identificación del empleado en la planilla mensual (las
     * primeras 14 columnas de COLUMNAS).
     */
    private static final String[] COLUMNAS_IDENTIDAD = {
            "Nº", "Tipo Doc.", "Nº Documento", "Ext.", "NUA/CUA",
            "Apellido Paterno", "Apellido Materno", "Nombre 1 / Otros", "País",
            "F. Nacimiento", "Sexo", "Jubilado", "Cargo", "F. Ingreso"
    };

    /**
     * Columnas de identificación del reporte de descuentos: solo Nº, documento,
     * nombre completo y cargo; sin Tipo Doc., Ext., NUA, País, F. Nacimiento,
     * Sexo, Jubilado ni F. Ingreso, y sin columna de Firma.
     */
    private static final String[] COLUMNAS_IDENTIDAD_DESCUENTOS = {
            "Nº", "Nº Documento", "Nombre Completo", "Cargo"
    };

    private static final BaseFont FUENTE_BASE = crearFuenteBase(BaseFont.HELVETICA);
    private static final BaseFont FUENTE_BASE_NEGRITA = crearFuenteBase(BaseFont.HELVETICA_BOLD);

    private static BaseFont crearFuenteBase(String nombre) {
        try {
            return BaseFont.createFont(nombre, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
        } catch (DocumentException | java.io.IOException e) {
            return null;
        }
    }

    private static final int[] ALINEACION = {
            Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT,
            Element.ALIGN_RIGHT, Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_LEFT,
            Element.ALIGN_LEFT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT,
            Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT,
            Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT,
            Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT, Element.ALIGN_RIGHT,
            Element.ALIGN_LEFT
    };

    /**
     * Alineación de las columnas de identificación del reporte de descuentos:
     * Nº y Documento a la derecha; Nombre Completo y Cargo a la izquierda.
     */
    private static final int[] ALINEACION_DESCUENTOS = {
            Element.ALIGN_RIGHT, Element.ALIGN_RIGHT,
            Element.ALIGN_LEFT, Element.ALIGN_LEFT
    };

    /**
     * Ancho máximo que puede exigir una cabecera para ensanchar una columna;
     * los títulos más largos se desplazan en varias líneas en vez de robar
     * ancho a las columnas de importes.
     */
    private static final float ANCHO_MAX_CABECERA = 1.2f * CM;

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final Color COLOR_CABECERA = new Color(0xEC, 0xEF, 0xF3);
    private static final Color COLOR_FILA_PAR = new Color(0xF5, 0xF7, 0xFA);

    private final PlanillaRepository planillaRepository;
    private final PlanillaDetalleRepository detalleRepository;
    private final PlanillaService planillaService;

    @Transactional(readOnly = true)
    public byte[] generar(Long planillaId) {
        Planilla planilla = planillaRepository.findById(planillaId)
                .orElseThrow(() -> new IllegalArgumentException("Planilla no encontrada"));
        List<PlanillaDetalle> detalles = detalleRepository.findByPlanillaIdOrderByItemAsc(planillaId);

        try {
            Document documento = new Document(new Rectangle(PAGE_HEIGHT, PAGE_WIDTH),
                    MARGEN_IZQ, MARGIN, MARGIN, MARGIN);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            PdfWriter.getInstance(documento, salida);
            documento.open();

            int mes = planilla.getPeriodoMes() != null ? planilla.getPeriodoMes() : 1;
            encabezado(documento, planilla,
                    "PLANILLA DE HABERES MES DE " + MESES[Math.floorMod(mes - 1, 12)]
                            + " " + planilla.getPeriodoAnio());

            List<Object[]> filas = new ArrayList<>();
            for (int i = 0; i < detalles.size(); i++) {
                filas.add(fila(detalles.get(i), i + 1));
            }
            documento.add(tabla(COLUMNAS, filas, totales(detalles), COL_TOTAL_INICIO,
                    ALINEACION, ALTO_FILA));
            documento.close();
            return salida.toByteArray();
        } catch (DocumentException e) {
            throw new IllegalStateException("Error al generar el PDF: " + e.getMessage(), e);
        }
    }

    /**
     * Reporte exclusivo de descuentos: mismo formato que la planilla mensual,
     * pero sin columnas de haberes; cada descuento (aporte o descuento) de la
     * planilla ocupa su propia columna, precedido por Total Ganado y seguido de
     * Total Desc., Líquido y Firma.
     */
    @Transactional(readOnly = true)
    public byte[] generarDescuentos(Long planillaId) {
        Planilla planilla = planillaRepository.findById(planillaId)
                .orElseThrow(() -> new IllegalArgumentException("Planilla no encontrada"));
        List<PlanillaDetalle> detalles = detalleRepository.findByPlanillaIdOrderByItemAsc(planillaId);
        DescuentoMatrizDTO.MatrizPlanilla matriz = planillaService.obtenerDescuentosPlanilla(planillaId);
        List<DescuentoMatrizDTO.ConceptoColumna> conceptos = matriz.conceptos();
        Map<Long, DescuentoMatrizDTO.Fila> porDetalle = new HashMap<>();
        for (DescuentoMatrizDTO.Fila f : matriz.filas()) {
            porDetalle.put(f.detalleId(), f);
        }

        String[] columnas = columnasDescuentos(conceptos);
        List<Object[]> filas = new ArrayList<>();
        for (int i = 0; i < detalles.size(); i++) {
            PlanillaDetalle d = detalles.get(i);
            DescuentoMatrizDTO.Fila fm = porDetalle.get(d.getId());
            Map<Long, BigDecimal> montos = fm != null && fm.montos() != null ? fm.montos() : Map.of();

            Object[] fila = new Object[columnas.length];
            System.arraycopy(identidadDescuentos(d, i + 1), 0, fila, 0,
                    COLUMNAS_IDENTIDAD_DESCUENTOS.length);
            int pos = COLUMNAS_IDENTIDAD_DESCUENTOS.length;
            fila[pos++] = num(d.getTotalGanado());
            for (DescuentoMatrizDTO.ConceptoColumna c : conceptos) {
                fila[pos++] = num(montos.get(c.id()));
            }
            fila[pos++] = num(d.getTotalDescuentos());
            fila[pos++] = num(d.getLiquidoPagable());
            filas.add(fila);
        }

        try {
            Document documento = new Document(new Rectangle(PAGE_HEIGHT, PAGE_WIDTH),
                    MARGEN_IZQ, MARGIN, MARGIN, MARGIN);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            PdfWriter.getInstance(documento, salida);
            documento.open();

            int mes = planilla.getPeriodoMes() != null ? planilla.getPeriodoMes() : 1;
            encabezado(documento, planilla,
                    "PLANILLA DE DESCUENTOS MES DE " + MESES[Math.floorMod(mes - 1, 12)]
                            + " " + planilla.getPeriodoAnio());

            documento.add(tabla(columnas, filas,
                    totalesDescuentos(detalles, conceptos, porDetalle),
                    COLUMNAS_IDENTIDAD_DESCUENTOS.length, ALINEACION_DESCUENTOS,
                    ALTO_FILA_DESCUENTOS));
            documento.close();
            return salida.toByteArray();
        } catch (DocumentException e) {
            throw new IllegalStateException("Error al generar el PDF: " + e.getMessage(), e);
        }
    }

    private void encabezado(Document documento, Planilla planilla, String titulo)
            throws DocumentException {
        Empresa empresa = planilla.getEmpresa();
        if (empresa != null) {
            Font fEmpresa = fuente(6f, Font.NORMAL);
            if (empresa.getNombre() != null && !empresa.getNombre().isBlank()) {
                documento.add(new Paragraph(empresa.getNombre(), fuente(6.5f, Font.BOLD)));
            }
            documento.add(new Paragraph(linea("SSU", empresa.getCnss()), fEmpresa));
            documento.add(new Paragraph(linea("NIT", empresa.getNit()), fEmpresa));
            documento.add(new Paragraph(linea("Zona", empresa.getZona()), fEmpresa));
            documento.add(new Paragraph(linea("Calle", empresa.getCalle()), fEmpresa));
            if (empresa.getCiudad() != null && !empresa.getCiudad().isBlank()) {
                documento.add(new Paragraph(empresa.getCiudad(), fEmpresa));
            }
            documento.add(new Paragraph(linea("Telf", empresa.getTelefono()), fEmpresa));
        }

        Paragraph pTitulo = new Paragraph(titulo, fuente(9f, Font.BOLD));
        pTitulo.setAlignment(Element.ALIGN_CENTER);
        pTitulo.setSpacingBefore(6f);
        pTitulo.setSpacingAfter(4f);
        documento.add(pTitulo);
    }

    private String[] columnasDescuentos(List<DescuentoMatrizDTO.ConceptoColumna> conceptos) {
        String[] columnas = new String[COLUMNAS_IDENTIDAD_DESCUENTOS.length + conceptos.size() + 3];
        System.arraycopy(COLUMNAS_IDENTIDAD_DESCUENTOS, 0, columnas, 0,
                COLUMNAS_IDENTIDAD_DESCUENTOS.length);
        int pos = COLUMNAS_IDENTIDAD_DESCUENTOS.length;
        columnas[pos++] = "Total Ganado";
        for (DescuentoMatrizDTO.ConceptoColumna c : conceptos) {
            columnas[pos++] = c.nombre();
        }
        columnas[pos++] = "Total Desc.";
        columnas[pos] = "Líquido";
        return columnas;
    }

    private Object[] totalesDescuentos(List<PlanillaDetalle> detalles,
                                       List<DescuentoMatrizDTO.ConceptoColumna> conceptos,
                                       Map<Long, DescuentoMatrizDTO.Fila> porDetalle) {
        BigDecimal tGanado = BigDecimal.ZERO;
        BigDecimal tTotalDesc = BigDecimal.ZERO;
        BigDecimal tLiquido = BigDecimal.ZERO;
        List<BigDecimal> porConcepto = new ArrayList<>();
        for (int i = 0; i < conceptos.size(); i++) {
            porConcepto.add(BigDecimal.ZERO);
        }
        for (PlanillaDetalle d : detalles) {
            tGanado = tGanado.add(nulo(d.getTotalGanado()));
            tTotalDesc = tTotalDesc.add(nulo(d.getTotalDescuentos()));
            tLiquido = tLiquido.add(nulo(d.getLiquidoPagable()));
            DescuentoMatrizDTO.Fila fm = porDetalle.get(d.getId());
            if (fm == null || fm.montos() == null) continue;
            for (int i = 0; i < conceptos.size(); i++) {
                BigDecimal monto = fm.montos().get(conceptos.get(i).id());
                porConcepto.set(i, porConcepto.get(i).add(nulo(monto)));
            }
        }
        Object[] totales = new Object[conceptos.size() + 3];
        totales[0] = num(tGanado);
        for (int i = 0; i < conceptos.size(); i++) {
            totales[i + 1] = num(porConcepto.get(i));
        }
        totales[conceptos.size() + 1] = num(tTotalDesc);
        totales[conceptos.size() + 2] = num(tLiquido);
        return totales;
    }

    private PdfPTable tabla(String[] columnas, List<Object[]> filas, Object[] totales,
                            int colTotalInicio, int[] alineacionesBase,
                            float altoFila) throws DocumentException {
        PdfPTable tabla = new PdfPTable(columnas.length);
        tabla.setWidthPercentage(100);
        tabla.setWidths(calcularAnchos(columnas, filas, totales, colTotalInicio));
        tabla.setHeaderRows(1);
        tabla.setSplitRows(false);
        boolean conFirma = "Firma".equals(columnas[columnas.length - 1]);

        Font cabecera = fuente(TAM_CABECERA, Font.BOLD);
        for (String columna : columnas) {
            PdfPCell celda = new PdfPCell(new Phrase(columna, cabecera));
            celda.setHorizontalAlignment(Element.ALIGN_CENTER);
            celda.setVerticalAlignment(Element.ALIGN_MIDDLE);
            celda.setBorderWidth(BORDE);
            celda.setBackgroundColor(COLOR_CABECERA);
            celda.setPadding(PADDING_CABECERA);
            celda.setMinimumHeight(altoFila);
            celda.setNoWrap(false);
            tabla.addCell(celda);
        }

        Font cuerpo = fuente(TAM_CUERPO, Font.NORMAL);
        Font negrita = fuente(TAM_CUERPO, Font.BOLD);
        int[] alineaciones = alineaciones(alineacionesBase, columnas.length, colTotalInicio);

        for (int i = 0; i < filas.size(); i++) {
            Color fondo = i % 2 == 1 ? COLOR_FILA_PAR : Color.WHITE;
            Object[] valores = filas.get(i);
            for (int j = 0; j < valores.length; j++) {
                tabla.addCell(celda(String.valueOf(valores[j]), cuerpo, alineaciones[j], fondo,
                        altoFila));
            }
        }

        PdfPCell etiqueta = new PdfPCell(new Phrase("TOTALES", negrita));
        etiqueta.setColspan(colTotalInicio);
        etiqueta.setHorizontalAlignment(Element.ALIGN_LEFT);
        etiqueta.setVerticalAlignment(Element.ALIGN_MIDDLE);
        etiqueta.setBorderWidth(BORDE);
        etiqueta.setPadding(PADDING_CELDA);
        etiqueta.setNoWrap(true);
        tabla.addCell(etiqueta);

        for (Object total : totales) {
            tabla.addCell(celda(String.valueOf(total), negrita, Element.ALIGN_RIGHT, Color.WHITE,
                    altoFila));
        }
        if (conFirma) {
            tabla.addCell(celda("", negrita, Element.ALIGN_LEFT, Color.WHITE, altoFila));
        }

        return tabla;
    }

    private Object[] totales(List<PlanillaDetalle> detalles) {
        BigDecimal tHaber = BigDecimal.ZERO, tBono = BigDecimal.ZERO,
                tOtros = BigDecimal.ZERO, tGanado = BigDecimal.ZERO, tAportes = BigDecimal.ZERO,
                tOtrosDesc = BigDecimal.ZERO, tTotalDesc = BigDecimal.ZERO, tLiquido = BigDecimal.ZERO;
        for (PlanillaDetalle d : detalles) {
            tHaber = tHaber.add(nulo(d.getHaberBasico()));
            tBono = tBono.add(nulo(d.getBonoAntigMonto()));
            tOtros = tOtros.add(nulo(d.getSalarioDominical()));
            tGanado = tGanado.add(nulo(d.getTotalGanado()));
            tAportes = tAportes.add(nulo(d.getTotalAportes()));
            tOtrosDesc = tOtrosDesc.add(nulo(d.getDescuentosVarios()));
            tTotalDesc = tTotalDesc.add(nulo(d.getTotalDescuentos()));
            tLiquido = tLiquido.add(nulo(d.getLiquidoPagable()));
        }
        return new Object[]{num(tHaber), num(tBono), num(tOtros), num(tGanado),
                num(tAportes), num(tOtrosDesc), num(tTotalDesc), num(tLiquido)};
    }

    /**
     * Alineación de cada columna: hasta colTotalInicio se usa el arreglo base
     * del reporte (mensual o descuentos); las columnas de importes van a la
     * derecha y la última (Firma) a la izquierda.
     */
    private int[] alineaciones(int[] base, int totalColumnas, int colTotalInicio) {
        int[] alineaciones = new int[totalColumnas];
        for (int i = 0; i < totalColumnas; i++) {
            if (i < colTotalInicio && i < base.length) {
                alineaciones[i] = base[i];
            } else {
                alineaciones[i] = i == totalColumnas - 1 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT;
            }
        }
        return alineaciones;
    }

    private float[] calcularAnchos(String[] columnas, List<Object[]> filas, Object[] totales,
                                   int colTotalInicio) {
        float[] anchos = new float[columnas.length];
        for (int i = 0; i < columnas.length; i++) {
            // La cabecera puede envolver en varias líneas, así que solo puede
            // ensanchar la columna hasta ANCHO_MAX_CABECERA; el ancho mínimo lo
            // dan los datos (que no se cortan).
            float anchoCabecera = 0f;
            for (String palabra : columnas[i].split("\\s+")) {
                anchoCabecera = Math.max(anchoCabecera, medirTexto(palabra, TAM_CABECERA, true));
            }
            anchoCabecera = Math.min(anchoCabecera, ANCHO_MAX_CABECERA);
            float anchoDato = 0f;
            for (Object[] fila : filas) {
                anchoDato = Math.max(anchoDato, medirTexto(fila[i], TAM_CUERPO, false));
            }
            int idxTotal = i - colTotalInicio;
            if (idxTotal >= 0 && idxTotal < totales.length) {
                anchoDato = Math.max(anchoDato, medirTexto(totales[idxTotal], TAM_CUERPO, true));
            }
            anchos[i] = Math.max(anchoCabecera + 2 * PADDING_CABECERA,
                    anchoDato + 2 * PADDING_CELDA) + 2 * BORDE;
        }
        anchos[0] = Math.max(anchos[0], ANCHO_MIN_NRO);
        anchos[anchos.length - 1] = Math.max(anchos[anchos.length - 1], ANCHO_MIN_FIRMA);

        float suma = 0f;
        for (float ancho : anchos) {
            suma += ancho;
        }
        if (suma > 0f && suma < ANCHO_UTIL) {
            float factor = ANCHO_UTIL / suma;
            for (int i = 0; i < anchos.length; i++) {
                anchos[i] *= factor;
            }
        }
        return anchos;
    }

    private float medirTexto(Object valor, float tamano, boolean negrita) {
        BaseFont base = negrita ? FUENTE_BASE_NEGRITA : FUENTE_BASE;
        if (base == null || valor == null) {
            return 0f;
        }
        String texto = String.valueOf(valor);
        return texto.isEmpty() ? 0f : base.getWidthPoint(texto, tamano);
    }

    /**
     * Columnas de identificación de la planilla mensual (las primeras
     * COLUMNAS_IDENTIDAD columnas).
     */
    private Object[] identidad(PlanillaDetalle d, int nro) {
        var empleado = d.getEmpleado();
        var persona = empleado != null ? empleado.getPersona() : null;
        return new Object[]{
                nro,
                valor(persona != null ? persona.getTipoDocumento() : null),
                valor(persona != null ? persona.getNroDocumento() : null),
                valor(empleado != null ? empleado.getOrigen() : null),
                valor(empleado != null ? empleado.getNuaCua() : null),
                valor(persona != null ? persona.getApellidoPaterno() : null),
                valor(persona != null ? persona.getApellidoMaterno() : null),
                valor(persona != null ? persona.getNombres() : null),
                valor(persona != null ? persona.getPaisNacionalidad() : null),
                persona != null && persona.getFechaNacimiento() != null
                        ? persona.getFechaNacimiento().format(FECHA) : "",
                valor(persona != null ? persona.getSexo() : null),
                empleado != null && Boolean.TRUE.equals(empleado.getJubilado()) ? "Sí" : "No",
                valor(empleado != null ? empleado.getCargo() : null),
                empleado != null && empleado.getFechaIngreso() != null
                        ? empleado.getFechaIngreso().format(FECHA) : ""
        };
    }

    /**
     * Columnas de identificación del reporte de descuentos (las primeras
     * COLUMNAS_IDENTIDAD_DESCUENTOS columnas): nombre completo en una sola
     * columna, sin Tipo Doc., Ext., NUA, País, F. Nacimiento, Sexo, Jubilado
     * ni F. Ingreso.
     */
    private Object[] identidadDescuentos(PlanillaDetalle d, int nro) {
        var empleado = d.getEmpleado();
        var persona = empleado != null ? empleado.getPersona() : null;
        return new Object[]{
                nro,
                valor(persona != null ? persona.getNroDocumento() : null),
                valor(empleado != null ? empleado.getNombresCompletos() : null),
                valor(empleado != null ? empleado.getCargo() : null)
        };
    }

    private Object[] fila(PlanillaDetalle d, int nro) {
        Object[] fila = new Object[COLUMNAS.length];
        System.arraycopy(identidad(d, nro), 0, fila, 0, COLUMNAS_IDENTIDAD.length);
        int pos = COLUMNAS_IDENTIDAD.length;
        fila[pos++] = num(d.getHorasTrabajadas());
        fila[pos++] = num(d.getHaberBasico());
        fila[pos++] = num(d.getBonoAntigMonto());
        fila[pos++] = num(d.getSalarioDominical());
        fila[pos++] = num(d.getTotalGanado());
        fila[pos++] = num(d.getTotalAportes());
        fila[pos++] = num(d.getDescuentosVarios());
        fila[pos++] = num(d.getTotalDescuentos());
        fila[pos++] = num(d.getLiquidoPagable());
        fila[pos] = "";
        return fila;
    }

    private PdfPCell celda(String texto, Font font, int alineacion, Color fondo, float altoFila) {
        PdfPCell celda = new PdfPCell(new Phrase(texto == null ? "" : texto, font));
        celda.setHorizontalAlignment(alineacion);
        celda.setVerticalAlignment(Element.ALIGN_MIDDLE);
        celda.setBorderWidth(BORDE);
        celda.setBackgroundColor(fondo);
        celda.setPadding(PADDING_CELDA);
        celda.setMinimumHeight(altoFila);
        celda.setNoWrap(true);
        return celda;
    }

    private Font fuente(float tamano, int estilo) {
        BaseFont base = (estilo & Font.BOLD) != 0 ? FUENTE_BASE_NEGRITA : FUENTE_BASE;
        if (base != null) {
            return new Font(base, tamano);
        }
        return new Font(Font.HELVETICA, tamano, estilo);
    }

    private String linea(String etiqueta, String valor) {
        return etiqueta + ": " + (valor == null ? "" : valor);
    }

    private String valor(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private BigDecimal nulo(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private String num(BigDecimal v) {
        return String.format(Locale.US, "%,.2f", nulo(v));
    }

    private String pct(BigDecimal v) {
        return v == null ? "" : String.format(Locale.US, "%.2f%%", v.multiply(new BigDecimal("100")));
    }
}
