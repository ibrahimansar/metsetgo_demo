package com.medsetgo.integration.hub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medsetgo.integration.hub.engine.AutoMapper;
import com.medsetgo.integration.hub.engine.JsonPaths;
import com.medsetgo.integration.hub.engine.MappingEngine;
import com.medsetgo.integration.hub.engine.SchemaInference;
import com.medsetgo.integration.hub.engine.TemplateEngine;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.FieldMapping;
import com.medsetgo.integration.hub.model.TransformType;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.medsetgo.integration.hub.model.FieldMapping.of;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The mapping engine on its own: paths, inference, transforms, coercion, templates, auto-mapping. */
class EngineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode json(String s) {
        try {
            return MAPPER.readTree(s.replace('\'', '"'));
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    @Nested
    class Paths {
        JsonNode doc = json("""
                {'d': {'results': [{'id': 1, 'tags': ['a','b'], 'addr': {'city': 'Berlin'}}, {'id': 2}],
                       '__next': 'http://x/next'},
                 '@odata.nextLink': 'http://x/odata-next',
                 'RETURN': [{'TYPE': 'S'}, {'TYPE': 'E', 'MESSAGE': 'boom'}]}""");

        @Test
        void readsNestedObjectsArraysAndIndexes() {
            assertThat(JsonPaths.read(doc, "d.results[0].addr.city").asText()).isEqualTo("Berlin");
            assertThat(JsonPaths.read(doc, "d.results[-1].id").asInt()).isEqualTo(2);
            assertThat(JsonPaths.read(doc, "d.results[0].tags[1]").asText()).isEqualTo("b");
            assertThat(JsonPaths.readAll(doc, "RETURN[*].TYPE")).extracting(JsonNode::asText).containsExactly("S", "E");
        }

        @Test
        void resolvesKeysThatContainDots() {
            assertThat(JsonPaths.read(doc, "@odata.nextLink").asText()).isEqualTo("http://x/odata-next");
            assertThat(JsonPaths.read(doc, "['@odata.nextLink']").asText()).isEqualTo("http://x/odata-next");
        }

        @Test
        void missingPathsAreMissingNotErrors() {
            assertThat(JsonPaths.read(doc, "d.nope.deeper").isMissingNode()).isTrue();
            assertThat(JsonPaths.read(doc, "d.results[9]").isMissingNode()).isTrue();
            assertThat(JsonPaths.toJava(JsonPaths.read(doc, "nothing"))).isNull();
        }

        @Test
        void recordsAcceptArraysSingleObjectsAndTheRoot() {
            assertThat(JsonPaths.records(doc, "d.results")).hasSize(2);
            assertThat(JsonPaths.records(doc, "d")).hasSize(1);
            assertThat(JsonPaths.records(json("[{'a':1},{'a':2},{'a':3}]"), "")).hasSize(3);
        }
    }

    @Nested
    class Inference {
        @Test
        void findsRecordArraysAndGuessesTheLargest() {
            JsonNode doc = json("{'RETURN':[{'TYPE':'S'}],'MATNRLIST':[{'MATERIAL':'1'},{'MATERIAL':'2'},{'MATERIAL':'3'}]}");
            assertThat(SchemaInference.guessRecordsPath(doc)).isEqualTo("MATNRLIST");
            assertThat(SchemaInference.recordArrays(doc)).extracting(SchemaInference.RecordArray::path)
                    .containsExactly("MATNRLIST", "RETURN");
        }

        @Test
        void infersFieldPathsTypesSamplesAndCoverage() {
            List<JsonNode> records = List.of(
                    json("{'sku':'A','price':{'amount':10.5},'tags':['x'],'active':true}"),
                    json("{'sku':'B','price':{'amount':3}}"));
            Map<String, SchemaInference.SourceField> fields = SchemaInference.fields(records, 50).stream()
                    .collect(Collectors.toMap(SchemaInference.SourceField::path, f -> f));
            assertThat(fields).containsKeys("sku", "price.amount", "tags[0]", "active");
            assertThat(fields.get("sku").coverage()).isEqualTo(100);
            assertThat(fields.get("active").coverage()).isEqualTo(50);
            assertThat(fields.get("price.amount").type()).isEqualTo("mixed");
            assertThat(fields.get("active").type()).isEqualTo("boolean");
        }
    }

    @Nested
    class Mapping {
        JsonNode sapMaterial = json("""
                {'MATERIAL':'000000000000300201','MATL_DESC':' Pedicle Screw ','MATL_TYPE':'ZIMP','BATCH_MGMT':'X',
                 'SERNP':'','PRICE':'410.00','EAN_UPC':'04012340300201'}""");

        List<FieldMapping> sap = List.of(
                of("id", "MATERIAL", TransformType.STRIP_LEADING_ZEROS),
                of("name", "MATL_DESC"),
                of("type", "MATL_TYPE", TransformType.VALUE_MAP, "ZIMP=IMPLANT;ZINS=INSTRUMENT"),
                of("lotManaged", "BATCH_MGMT", TransformType.TO_BOOLEAN),
                of("serialManaged", "SERNP", TransformType.NOT_EMPTY),
                of("gtin", "EAN_UPC"),
                of("listPrice", "PRICE", TransformType.TO_NUMBER));

        @Test
        void mapsAnSapMaterialIntoTheCanonicalShape() {
            MappingEngine.MappedRecord r = MappingEngine.map(sapMaterial, null, CanonicalEntity.MATERIAL, sap);
            assertThat(r.errors()).isEmpty();
            assertThat(r.externalId()).isEqualTo("300201");
            assertThat(r.data().get("name").asText()).isEqualTo("Pedicle Screw");
            assertThat(r.data().get("type").asText()).isEqualTo("IMPLANT");
            assertThat(r.data().get("lotManaged").asBoolean()).isTrue();
            assertThat(r.data().get("serialManaged").asBoolean()).isFalse();
            assertThat(r.data().get("gtin").asText()).isEqualTo("04012340300201");
            assertThat(r.data().get("listPrice").decimalValue()).isEqualByComparingTo("410");
            assertThat(r.data().get("uom").asText()).as("field default").isEqualTo("EA");
        }

        @Test
        void reportsMissingRequiredFieldsAndBadEnumsWithoutThrowing() {
            JsonNode bad = json("{'MATERIAL':'1','MATL_DESC':'','MATL_TYPE':'ZXXX'}");
            MappingEngine.MappedRecord r = MappingEngine.map(bad, null, CanonicalEntity.MATERIAL,
                    List.of(of("id", "MATERIAL"), of("name", "MATL_DESC"), of("type", "MATL_TYPE")));
            assertThat(r.valid()).isFalse();
            assertThat(r.errors()).anyMatch(e -> e.startsWith("name is required"));
            assertThat(r.errors()).anyMatch(e -> e.contains("'ZXXX' is not one of INSTRUMENT, IMPLANT"));
        }

        @Test
        void valueMapWildcardAndPassThrough() {
            JsonNode rec = json("{'t':'ZFOO','p':'hospital'}");
            assertThat(MappingEngine.map(rec, null, CanonicalEntity.MATERIAL, List.of(of("id", "t"), of("name", "t"),
                    of("type", "t", TransformType.VALUE_MAP, "ZIMP=IMPLANT;*=INSTRUMENT"))).data().get("type").asText())
                    .isEqualTo("INSTRUMENT");
            // No match, no wildcard: the value passes through and coercion upper-cases it.
            assertThat(MappingEngine.map(rec, null, CanonicalEntity.PARTNER, List.of(of("id", "t"), of("name", "t"),
                    of("type", "p", TransformType.VALUE_MAP, "x=y"))).data().get("type").asText())
                    .isEqualTo("HOSPITAL");
        }

        @Test
        void sapQuantitiesBooleansAndNegatives() {
            JsonNode rec = json("{'q':'2.000','c':'X','n':'5.000-','frac':'2.5'}");
            var bom = MappingEngine.map(rec, json("{'id':'K1'}"), CanonicalEntity.KIT_BOM_LINE, List.of(
                    of("kitTemplateId", "$context.id"), of("materialId", "c"),
                    of("quantity", "q", TransformType.TO_INTEGER), of("critical", "c", TransformType.TO_BOOLEAN)));
            assertThat(bom.errors()).isEmpty();
            assertThat(bom.data().get("quantity").asInt()).isEqualTo(2);
            assertThat(bom.data().get("kitTemplateId").asText()).isEqualTo("K1");
            assertThat(bom.externalId()).isEqualTo("K1:X");

            var stock = MappingEngine.map(rec, null, CanonicalEntity.STOCK, List.of(
                    of("materialId", "c"), of("plant", null, TransformType.CONSTANT, "1000"),
                    of("quantityOnHand", "frac")));
            assertThat(stock.errors()).singleElement().asString().contains("not a whole number");

            var negative = MappingEngine.map(rec, null, CanonicalEntity.STOCK, List.of(
                    of("materialId", "c"), of("plant", null, TransformType.CONSTANT, "1000"),
                    of("quantityOnHand", "n", TransformType.TO_INTEGER)));
            assertThat(negative.data().get("quantityOnHand").asInt()).isEqualTo(-5);
        }

        @Test
        void templateAndConstantTransforms() {
            JsonNode rec = json("{'WERKS':'1000','LGORT':'0001','MATNR':'42','Q':'1'}");
            var r = MappingEngine.map(rec, null, CanonicalEntity.STOCK, List.of(
                    of("materialId", "MATNR"),
                    new FieldMapping("plant", null, TransformType.TEMPLATE, "{{WERKS}}/{{LGORT}}", null),
                    of("quantityOnHand", "Q", TransformType.TO_INTEGER)));
            assertThat(r.data().get("plant").asText()).isEqualTo("1000/0001");
            assertThat(r.externalId()).isEqualTo("42:1000/0001");
        }

        @Test
        void mappingDefaultBeatsFieldDefault() {
            JsonNode rec = json("{'id':'1','n':'X'}");
            var r = MappingEngine.map(rec, null, CanonicalEntity.KIT_TEMPLATE, List.of(of("id", "id"), of("name", "n"),
                    new FieldMapping("turnaroundDays", "missing", TransformType.NONE, null, "5")));
            assertThat(r.data().get("turnaroundDays").asInt()).isEqualTo(5);
            assertThat(r.data().get("specialty").asText()).isEqualTo("GENERAL");
        }
    }

    @Nested
    class Templates {
        JsonNode request = json("""
                {'caseNumber':'CASE-1','movementType':'GOODS_ISSUE','partnerId':'100001',
                 'lines':[{'materialId':'300201','quantity':2,'serialOrLot':null},{'materialId':'7','quantity':1,'serialOrLot':'L1'}]}""");

        @Test
        void rendersAnSapBodyWithEachFiltersAndRootAccess() {
            JsonNode template = json("""
                    {'HDR':{'REF':'{{caseNumber}}','CODE':'{{movementType|map:GOODS_ISSUE=03,GOODS_RECEIPT=01}}'},
                     'ITEMS':{'$each':'lines','$template':{
                        'MATERIAL':'{{materialId|pad:18}}','QTY':'{{quantity}}','BATCH':'{{serialOrLot|default:}}',
                        'MOVE':'{{$root.movementType|map:GOODS_ISSUE=601}}','TXT':'{{materialId}} x{{quantity}}'}}}""");
            JsonNode out = TemplateEngine.renderJson(template, TemplateEngine.Scope.of(request));
            assertThat(out.at("/HDR/REF").asText()).isEqualTo("CASE-1");
            assertThat(out.at("/HDR/CODE").asText()).isEqualTo("03");
            assertThat(out.at("/ITEMS").size()).isEqualTo(2);
            assertThat(out.at("/ITEMS/0/MATERIAL").asText()).isEqualTo("000000000000300201");
            assertThat(out.at("/ITEMS/0/QTY").isInt()).as("a lone placeholder keeps its JSON type").isTrue();
            assertThat(out.at("/ITEMS/0/BATCH").asText()).isEmpty();
            assertThat(out.at("/ITEMS/1/BATCH").asText()).isEqualTo("L1");
            assertThat(out.at("/ITEMS/1/MOVE").asText()).isEqualTo("601");
            assertThat(out.at("/ITEMS/1/TXT").asText()).isEqualTo("7 x1");
        }

        @Test
        void numericFiltersAndDates() {
            JsonNode data = json("{'p':'12.5','s':'0042'}");
            assertThat(TemplateEngine.renderString("{{p|fixed:2}} {{s|strip0}} {{s|int}}", TemplateEngine.Scope.of(data)))
                    .isEqualTo("12.50 42 42");
            assertThat(TemplateEngine.renderString("{{$now.sap}}", TemplateEngine.Scope.of(data))).matches("\\d{8}");
            assertThatThrownBy(() -> TemplateEngine.renderString("{{p|nope}}", TemplateEngine.Scope.of(data)))
                    .hasMessageContaining("Unknown template filter");
        }
    }

    @Nested
    class AutoMapping {
        @Test
        void mapsSapNamesAndProposesSapTransforms() {
            List<JsonNode> records = List.of(json("""
                    {'MATERIAL':'000000000000200101','MATL_DESC':'Driver','MATL_TYPE':'ZINS','BATCH_MGMT':'',
                     'EAN_UPC':'04012340200101','PRICE':'0.00'}"""), json("""
                    {'MATERIAL':'000000000000300201','MATL_DESC':'Screw','MATL_TYPE':'ZIMP','BATCH_MGMT':'X',
                     'EAN_UPC':'04012340300201','PRICE':'410.00'}"""));
            Map<String, FieldMapping> m = AutoMapper.suggest(CanonicalEntity.MATERIAL, SchemaInference.fields(records, 50), records, false)
                    .stream().collect(Collectors.toMap(FieldMapping::getTargetField, x -> x));
            assertThat(m.get("id").getSourcePath()).isEqualTo("MATERIAL");
            assertThat(m.get("id").getTransform()).isEqualTo(TransformType.STRIP_LEADING_ZEROS);
            assertThat(m.get("name").getSourcePath()).isEqualTo("MATL_DESC");
            assertThat(m.get("type").getTransform()).isEqualTo(TransformType.VALUE_MAP);
            assertThat(m.get("type").getTransformArg()).contains("ZINS=INSTRUMENT").contains("ZIMP=IMPLANT");
            assertThat(m.get("lotManaged").getTransform()).isEqualTo(TransformType.TO_BOOLEAN);
            assertThat(m.get("gtin").getTransform()).as("GTIN zeros are significant").isEqualTo(TransformType.NONE);
            assertThat(m.get("listPrice").getTransform()).isEqualTo(TransformType.TO_NUMBER);
        }

        @Test
        void prefersTheRecordsOwnNameOverANestedOne() {
            List<JsonNode> records = List.of(json("""
                    {'sku':'ZS-1','title':'Cup','category':'implant','batch_tracked':true,
                     'price':{'amount':10.5},'manufacturer':{'name':'Zenith'}}"""));
            Map<String, FieldMapping> m = AutoMapper.suggest(CanonicalEntity.MATERIAL, SchemaInference.fields(records, 50), records, false)
                    .stream().collect(Collectors.toMap(FieldMapping::getTargetField, x -> x));
            assertThat(m.get("id").getSourcePath()).isEqualTo("sku");
            assertThat(m.get("name").getSourcePath()).isEqualTo("title");
            assertThat(m.get("manufacturer").getSourcePath()).isEqualTo("manufacturer.name");
            assertThat(m.get("lotManaged").getSourcePath()).isEqualTo("batch_tracked");
            assertThat(m.get("listPrice").getSourcePath()).isEqualTo("price.amount");
            assertThat(m.get("type").getTransform()).as("already valid once upper-cased").isEqualTo(TransformType.NONE);
        }

        @Test
        void fanOutMapsTheParentKeyAndGuessesPartnerRoles() {
            List<JsonNode> records = List.of(json("{'id':'A','display_name':'X','role':'rep'}"),
                    json("{'id':'B','display_name':'Y','role':'hospital'}"));
            Map<String, FieldMapping> partner = AutoMapper.suggest(CanonicalEntity.PARTNER, SchemaInference.fields(records, 50), records, false)
                    .stream().collect(Collectors.toMap(FieldMapping::getTargetField, x -> x));
            assertThat(partner.get("type").getTransformArg()).contains("rep=SALES_REP").contains("hospital=HOSPITAL");

            List<FieldMapping> bom = AutoMapper.suggest(CanonicalEntity.KIT_BOM_LINE, List.of(), List.of(), true);
            assertThat(bom).singleElement().satisfies(f -> assertThat(f.getSourcePath()).isEqualTo("$context.id"));
        }
    }
}
